#!/usr/bin/env python3
"""Send made-up payment callbacks to the local receiver.

Each scenario builds JSON shaped like the payment provider's payment callback and
sends exactly the bytes it built. All times are relative to now, so the
diagnostic queries ("stuck for more than an hour", "last 7 days") find them.

    python3 send_callback.py                  # every scenario
    python3 send_callback.py --only stuck     # one scenario
    python3 send_callback.py --list
    python3 send_callback.py --dry-run        # print the bodies, send nothing
    python3 send_callback.py --check          # also check each outcome in callbacks.db

Payment IDs carry a run ID (default: the current time), so running the script
again creates new payments instead of replaying old ones.
"""

import argparse
import json
import re
import sqlite3
import sys
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone
from decimal import Decimal
from pathlib import Path

NOW = datetime.now(timezone.utc).replace(microsecond=0)
DECLINE_REASONS = {
    "03": "Declined by Antifraud",
    "10": "Declined by bank (reason not specified)",
    "12": "Soft decline: EMV 3DS Authentication required",
    "13": "Insufficient funds",
    "19": "Incorrect payment data",
}


def to_json(callback):
    """Compact JSON text. Decimal amounts become JSON numbers with their digits kept exactly
    (25.00 stays 25.00), which plain json.dumps can't do: floats would turn it into 25.0."""
    text = json.dumps(callback, separators=(",", ":"), ensure_ascii=False, default=_mark_decimal)
    return re.sub(r'"__decimal__:(-?[0-9]+(?:\.[0-9]+)?)"', r"\1", text)


def _mark_decimal(value):
    if isinstance(value, Decimal):
        if not value.is_finite():
            raise ValueError(f"can't write {value} as a JSON number")
        # "f" always gives plain digits: Decimal("1E+3") becomes 1000, not 1E+3.
        return f"__decimal__:{format(value, 'f')}"
    raise TypeError(f"can't write {type(value).__name__} as JSON")


def iso(moment):
    return moment.strftime("%Y-%m-%dT%H:%M:%SZ")


def ago(**delta):
    return NOW - timedelta(**delta)


def card_rrn(payment_id, status):
    """A made-up retrieval reference number (rrn). The bank gives one once it has authorized a card payment,
    so there is none while the payment is NEW or IN_PROGRESS, or when it is DECLINED."""
    return None if status in ("NEW", "IN_PROGRESS", "DECLINED") else "rrn-" + payment_id


def payment_callback(payment_id, status, created, sent, amount=Decimal("25.00"), decline_code=None,
                     rrn=None, arn=None, payment_method="BANKCARD"):
    """rrn and arn are strings, sent only when given. Only BANKCARD callbacks carry a card_account."""
    payment_data = {
        "id": payment_id,
        "status": status,
        "amount": amount,
        "currency": "EUR",
        "created": iso(created),
    }
    if rrn:
        payment_data["rrn"] = rrn
    if arn:
        payment_data["arn"] = arn
    if decline_code:
        payment_data["decline_code"] = decline_code
        payment_data["decline_reason"] = DECLINE_REASONS.get(decline_code, "Declined")
    callback = {
        "callback_time": iso(sent),
        "payment_method": payment_method,
        "merchant_order": {"id": "order-" + payment_id, "description": "Test order"},
    }
    if payment_method == "BANKCARD":
        callback["card_account"] = {
            "masked_pan": "411111...1111",
            "issuing_country_code": "DE",
            "holder": "Test Holder",
            "card_brand": "VISA",
            "expiration": "12/2030",
        }
    callback["customer"] = {"email": "customer@example.com", "id": "cust-1", "locale": "en"}
    callback["payment_data"] = payment_data
    return callback


def refund_callback(payment_id, refund_id, status, created, sent, amount, remaining):
    return {
        "callback_time": iso(sent),
        "payment_method": "BANKCARD",
        "merchant_order": {"id": "order-" + payment_id},
        # Refund callbacks nest the card fields under card_account.card, unlike payment callbacks.
        "card_account": {
            "card": {"masked_pan": "411111...1111", "card_brand": "VISA", "issuing_country_code": "DE"},
        },
        "payment_data": {"id": payment_id, "remaining_amount": remaining},
        "refund_data": {
            "id": refund_id,
            "status": status,
            "amount": amount,
            "currency": "EUR",
            "created": iso(created),
        },
    }


def scenarios(run):
    """Each scenario is a list of (merchant ID, callback, expected outcome)."""
    a = lambda n: f"pay-a-{run}-{n}"
    b = lambda n: f"pay-b-{run}-{n}"

    def lifecycle(merchant, pid, created, statuses, payment_method="BANKCARD"):
        """A payment moving through statuses, one minute apart. Only card payments get an rrn."""
        return [(merchant, payment_callback(pid, s, created, created + timedelta(minutes=i + 1),
                                            rrn=card_rrn(pid, s) if payment_method == "BANKCARD" else None,
                                            payment_method=payment_method), "applied")
                for i, s in enumerate(statuses)]

    success = []
    for n, days in (("001", 1), ("002", 2), ("003", 4)):
        success += lifecycle("m-alpha", a(n), ago(days=days), ["NEW", "IN_PROGRESS", "AUTHORIZED", "COMPLETED"])
    success += lifecycle("m-beta", b("001"), ago(days=1, hours=2), ["NEW", "IN_PROGRESS", "AUTHORIZED", "COMPLETED"])
    success += lifecycle("m-beta", b("002"), ago(days=3), ["NEW", "IN_PROGRESS", "AUTHORIZED", "COMPLETED"])

    declines = []
    for n, code, days in (("010", "13", 1), ("011", "10", 2), ("012", "03", 3), ("013", "12", 5), ("014", "19", 6)):
        created = ago(days=days, hours=1)
        declines += lifecycle("m-alpha", a(n), created, ["NEW", "IN_PROGRESS"])
        declines.append(("m-alpha", payment_callback(a(n), "DECLINED", created, created + timedelta(minutes=3),
                                                     decline_code=code), "applied"))

    created = ago(days=1, hours=5)
    out_of_order = [
        ("m-alpha", payment_callback(a("020"), "IN_PROGRESS", created, created + timedelta(minutes=1)), "applied"),
        ("m-alpha", payment_callback(a("020"), "COMPLETED", created, created + timedelta(minutes=3),
                                     rrn=card_rrn(a("020"), "COMPLETED")), "applied"),
        ("m-alpha", payment_callback(a("020"), "AUTHORIZED", created, created + timedelta(minutes=2),
                                     rrn=card_rrn(a("020"), "AUTHORIZED")), "stale"),
    ]

    created = ago(days=2, hours=3)
    impossible = [
        ("m-alpha", payment_callback(a("030"), "DECLINED", created, created + timedelta(minutes=1),
                                     decline_code="13"), "applied"),
        ("m-alpha", payment_callback(a("030"), "COMPLETED", created, created + timedelta(minutes=2),
                                     rrn=card_rrn(a("030"), "COMPLETED")), "unexpected"),
    ]

    created = ago(hours=3)
    stuck = lifecycle("m-alpha", a("040"), created, ["NEW", "IN_PROGRESS"])

    # m-beta declines far more often than m-alpha, mostly insufficient funds and soft declines.
    many_declines = []
    codes = ["13", "13", "13", "13", "12", "12", "12", "10", "10", "03", "19", "13"]
    for i, code in enumerate(codes):
        created = ago(days=i % 6, hours=2 + i)
        pid = b(f"{100 + i}")
        many_declines += lifecycle("m-beta", pid, created, ["NEW", "IN_PROGRESS"])
        many_declines.append(("m-beta", payment_callback(pid, "DECLINED", created, created + timedelta(minutes=3),
                                                         decline_code=code), "applied"))

    # The arn can arrive in a later callback. This one repeats COMPLETED with the arn and without the rrn;
    # the receiver should keep the stored rrn and add the arn.
    created = ago(days=2, hours=6)
    late_arn = lifecycle("m-alpha", a("050"), created, ["NEW", "IN_PROGRESS", "AUTHORIZED", "COMPLETED"])
    late_arn.append(("m-alpha", payment_callback(a("050"), "COMPLETED", created, created + timedelta(days=1),
                                                 arn="arn-" + a("050")), "applied"))

    # A payment that isn't a card payment: no card_account, no rrn, no arn. The method name is made up.
    non_card = lifecycle("m-beta", b("060"), ago(days=1, hours=8), ["NEW", "IN_PROGRESS", "COMPLETED"],
                         payment_method="EWALLET")

    refund_created = ago(hours=20)
    refund = [("m-alpha", refund_callback(a("001"), f"ref-a-{run}-001", "COMPLETED", refund_created,
                                          refund_created + timedelta(minutes=1), Decimal("10.00"), Decimal("15.00")), "logged")]

    return {
        "success": success,
        "declines": declines,
        "out_of_order": out_of_order,
        "impossible": impossible,
        "stuck": stuck,
        "many_declines": many_declines,
        "late_arn": late_arn,
        "non_card": non_card,
        "refund": refund,
    }


# Talk to the receiver directly. urllib would otherwise send even localhost requests through any proxy set in
# HTTP_PROXY / HTTPS_PROXY, and they would fail or never reach the receiver.
DIRECT = urllib.request.build_opener(urllib.request.ProxyHandler({}))


def send(url, merchant, body):
    request = urllib.request.Request(f"{url}/callbacks/{merchant}", data=body.encode("utf-8"), method="POST",
                                     headers={"Content-Type": "application/json"})
    try:
        with DIRECT.open(request, timeout=10) as response:
            return response.status, response.read().decode()
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()


def open_db(path):
    """Opens the receiver's database read-only, or returns None when it doesn't exist."""
    db = Path(path).resolve()
    if not db.exists():
        return None
    return sqlite3.connect(db.as_uri() + "?mode=ro", uri=True)


def last_event_id(db):
    return db.execute("SELECT COALESCE(MAX(id), 0) FROM callback_events").fetchone()[0]


def check_outcomes(db, after_id, sent):
    """Compares the event rows written after after_id with what was sent, in order.
    Assumes nothing else sent callbacks to the receiver at the same time."""
    rows = db.execute("SELECT merchant_id, payment_id, outcome FROM callback_events WHERE id > ? ORDER BY id",
                      (after_id,)).fetchall()
    problems = []
    if len(rows) != len(sent):
        problems.append(f"sent {len(sent)} callbacks but found {len(rows)} new event rows")
    for (merchant, payment_id, expected, label), row in zip(sent, rows):
        if row != (merchant, payment_id, expected):
            problems.append(f"{label}: stored as {row[2]} for {row[0]} {row[1]}")
    return problems


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--url", default="http://localhost:8080")
    parser.add_argument("--only", action="append", help="scenario to send; repeat for several")
    parser.add_argument("--run-id", default=NOW.strftime("%m%d%H%M%S"))
    parser.add_argument("--list", action="store_true", help="list the scenarios and exit")
    parser.add_argument("--dry-run", action="store_true", help="print the bodies instead of sending them")
    parser.add_argument("--check", action="store_true",
                        help="after sending, check each callback's outcome in the receiver's database")
    parser.add_argument("--db", default="callbacks.db", help="the receiver's database, for --check")
    args = parser.parse_args()

    all_scenarios = scenarios(args.run_id)
    if args.list:
        for name, callbacks in all_scenarios.items():
            print(f"{name:14} {len(callbacks)} callbacks")
        return 0
    unknown = set(args.only or []) - set(all_scenarios)
    if unknown:
        parser.error("unknown scenario: " + ", ".join(sorted(unknown)))

    db = None
    if args.check and not args.dry_run:
        db = open_db(args.db)
        if db is None:
            print(f"--check needs the receiver's database, and {args.db} doesn't exist. Start the receiver first.")
            return 1
        start_id = last_event_id(db)
    sent = []

    failures = 0
    for name in args.only or all_scenarios:
        print(f"== {name}")
        for merchant, callback, expected in all_scenarios[name]:
            # Build the bytes once and send exactly these, so a signature over them would stay valid.
            body = to_json(callback)
            data = callback.get("refund_data") or callback["payment_data"]
            label = f"{merchant:8} {callback['payment_data']['id']:24} {data['status']:12} expect {expected}"
            if args.dry_run:
                print(f"{label}\n  {body}")
                continue
            try:
                status, reply = send(args.url, merchant, body)
            except OSError as e:
                print(f"Can't reach {args.url}: {e}. Is the receiver running (./mvnw spring-boot:run)?")
                return 1
            ok = status == 200 and reply == "OK"
            failures += not ok
            sent.append((merchant, callback["payment_data"].get("id"), expected, label))
            print(f"{label}  -> {status} {reply}")
    if failures:
        print(f"{failures} callbacks were not accepted")
    if db is not None:
        problems = check_outcomes(db, start_id, sent)
        for problem in problems:
            print("MISMATCH " + problem)
        print(f"check: {len(sent) - len(problems)} of {len(sent)} outcomes as expected" if problems
              else f"check: all {len(sent)} outcomes as expected")
        failures += len(problems)
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
