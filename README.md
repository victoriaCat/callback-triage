# callback-triage

A small Java receiver for payment provider callbacks (webhooks). It stores every callback in SQLite, ships with diagnostic SQL, comes with a Python script that sends test callbacks, and includes a Claude Code skill that diagnoses callback problems. All data in it is made up.

## What it shows

- **A callback receiver** (Spring Boot 4, Java 21) at `POST /callbacks/{merchantId}`, one path per test merchant. It reads the body as raw bytes, works out whether it's a payment or a refund callback, and decides from the payment life cycle whether the new status may replace the stored one.
- **Payment data in SQLite**: a `payments` table with the latest status of each payment, and a `callback_events` table with one row per callback and what the receiver did with it (`applied`, `stale`, `unexpected`, `logged` or `invalid`).
- **Diagnostic SQL** in `sql/`: stuck payments, approval rate per merchant, top decline codes, stale and unexpected callbacks, and one payment's history.
- **`/diagnose`**, a Claude Code skill that diagnoses callback problems (`.claude/skills/diagnose/SKILL.md`). Given a merchant, payment or refund ID, Claude Code runs the diagnostic SQL with `sqlite3 -readonly`, reads the app log, and writes a short note: symptom, evidence (the rows and log lines it used), likely layer (platform, configuration, merchant code, or a bank or customer decision) and next step.

## Rules from the payment provider's docs

These come from the payment provider's callback request format, payment callback and transaction life cycle docs:

- A callback with `refund_data` is a refund callback; otherwise it's a payment callback. In a refund callback, `payment_data` holds only the refunded payment's `id` and `remaining_amount`, so its status is never read.
- The receiver must reply `200` (`OK`) for a callback to count as delivered. Anything else is retried, at growing intervals from 5 minutes to 24 hours, for about 37 hours in all.
- The allowed status moves follow the life cycle diagram: NEW → IN_PROGRESS → AUTHORIZED → COMPLETED, with DECLINED, VOIDED, refunds and chargebacks branching off (the full table is in `CLAUDE.md`). The callback has no "updated" field, so order comes from the status, not from a timestamp.
- A cancel callback leaves out the transaction ID, and `payment_data.status` is only mandatory for some payment methods, so the receiver must cope with both missing.
- The decline codes and their meanings used by `/diagnose`.

These are this project's own choices, not the provider's:

- A status reachable by moving forward (even skipping steps) is `applied`; one the stored status could have come from is `stale`; anything else is `unexpected`. Stale and unexpected callbacks never overwrite the stored status.
- CANCELLED and TERMINATED aren't on the life cycle diagram; they're treated as final and reachable from NEW, IN_PROGRESS or AUTHORIZED.
- A status the receiver doesn't know is `unexpected`, keeps the stored status and creates no payment.
- A body that isn't valid JSON is recorded as `invalid`, gets `400` and has its first 200 bytes logged.
- A merchant ID not listed in `application.yaml` gets `404`.
- A callback for a payment ID that belongs to another merchant is `unexpected` and leaves that payment unchanged.
- A new payment needs a positive amount (at most 3 decimals and 15 whole digits) and a three-letter currency code; otherwise the callback is only `logged`.
- Who most likely owns each decline code, and whether to retry.

## How to run it

You need Java 21, Python 3 and the `sqlite3` command line tool.

```bash
./mvnw test                  # run the tests
./mvnw spring-boot:run       # start the receiver on http://localhost:8080
python3 send_callback.py     # in another terminal: send the test scenarios
```

The receiver writes `callbacks.db` and `logs/callbacks.log` in the working directory (both git-ignored). The test merchants are `m-alpha` and `m-beta`, set in `src/main/resources/application.yaml`.

`send_callback.py --list` shows the scenarios: successful payments, declines with different codes, an out-of-order update (`stale`), an impossible move (`unexpected`), a payment stuck in IN_PROGRESS, a merchant with many declines (`m-beta`), an arn arriving in a later callback, a payment without a card, and a refund (`logged`). `--only <scenario>` sends one, `--dry-run` prints the bodies without sending them, and `--check` reads `callbacks.db` afterwards and checks that every callback got its expected outcome.

Run a query yourself:

```bash
sqlite3 -readonly -header -column callbacks.db -cmd ".param set :merchant_id 'm-beta'" ".read sql/03_top_decline_codes.sql"
```

Or ask Claude Code: `/diagnose m-beta`, or `/diagnose <payment ID>`, or `/diagnose <refund ID>`.

## What production would add

- **Signature checks**: verify each callback's signature over the raw body with the merchant's callback secret (from an env var), reply `401` on a mismatch and record it as `rejected`. The `signature_valid` column is already there, set to 1.
- **Duplicate detection**: record a repeated callback with the same status as `duplicate` instead of applying it again.
- **Refund handling**: a `refunds` table keyed by refund ID, with its own short life cycle and the remaining amount for reconciliation.
- **Cancel callbacks** matched to their payment by merchant order ID, since they arrive without a payment ID.
- A `decline_codes` table, so the queries can show each code's likely owner.
- A real database instead of SQLite, alerting on stuck payments and rejected callbacks, and log retention that doesn't keep personal data.
