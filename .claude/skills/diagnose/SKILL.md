---
name: diagnose
description: Diagnose payment callback problems for one merchant, payment or refund ID, using the receiver's SQLite data and log. Use when asked why a merchant has declines, stuck or odd payments, or what happened to a payment.
argument-hint: <merchant, payment or refund ID>
allowed-tools: Bash(sqlite3 -readonly *), Bash(grep *), Bash(tail *), Read
---

# Diagnose callback problems

The ID to diagnose is: `$ARGUMENTS`

Work read-only. Run every query as `sqlite3 -readonly ...` against `callbacks.db` in the repository root, and only read `logs/callbacks.log`. Never change data, config or code while diagnosing.

## 1. Check the argument

- If the argument is empty, ask for a merchant, payment or refund ID and stop.
- Accept it only if it matches `^[A-Za-z0-9._-]+$`. Otherwise say it isn't a valid ID and stop; never put other text into a query.
- If `callbacks.db` doesn't exist, say the receiver hasn't stored anything yet (start it and run `python3 send_callback.py`) and stop.

## 2. Work out what the ID is

```bash
sqlite3 -readonly callbacks.db -cmd ".param set :id '$ID'" \
  "SELECT CASE
     WHEN EXISTS (SELECT 1 FROM callback_events WHERE merchant_id = :id) THEN 'merchant'
     WHEN EXISTS (SELECT 1 FROM callback_events WHERE payment_id = :id) THEN 'payment'
     WHEN EXISTS (SELECT 1 FROM callback_events WHERE refund_id = :id) THEN 'refund'
   END"
```

If it prints nothing (an empty line), say no callbacks were stored for that ID, list the known merchants (`SELECT DISTINCT merchant_id FROM callback_events`) and stop.

## 3. Gather the evidence

Run the queries with headers so the rows can be quoted: `sqlite3 -readonly -header -column callbacks.db -cmd ".param set :merchant_id '$ID'" ".read sql/<file>"`.

**For a merchant ID**, run all of these:
- `sql/02_approval_rate.sql` (no parameter): this merchant's approval rate next to the others.
- `sql/03_top_decline_codes.sql` with `:merchant_id`.
- `sql/01_stuck_payments.sql` with `:merchant_id`.
- `sql/04_stale_unexpected.sql` with `:merchant_id`.
- Outcomes today: `SELECT outcome, COUNT(*) FROM callback_events WHERE merchant_id = :merchant_id AND datetime(received_at) >= datetime('now', 'start of day') GROUP BY outcome`.

**For a payment ID**, run:
- `sql/05_payment_history.sql` with `.param set :payment_id '$ID'`.
- The payment row: `SELECT * FROM payments WHERE id = :payment_id`.

**For a refund ID**, first find the refunded payment, then diagnose the refund in that payment's context:
- The refund's callbacks: `SELECT id, payment_id, status, outcome, callback_time, received_at FROM callback_events WHERE refund_id = :refund_id ORDER BY id` (with `.param set :refund_id '$ID'`).
- Take the `payment_id` from those rows. If it's empty, say the refund callback didn't name its payment, and continue with the refund rows alone.
- Otherwise run `sql/05_payment_history.sql` and the payment row query above with that payment ID. Refund callbacks are only `logged` in the core, so a refund never changes the payment's status.

Then read the log lines for the ID, with line numbers: `grep -n -- "$ID" logs/callbacks.log | tail -n 50`. A payment callback with a decline code shows it as `code=<code>` after the outcome. For a refund, the lines show it as `refund=<ID>`; also read the payment's lines with its payment ID. For a merchant, also look for its `outcome=invalid`, `note=` and `reason=unknown_merchant` lines. If the log is missing, say so and continue with the database alone.

## 4. Decide the likely layer

Pick one, and say how sure you are:
- **Platform**: technical failures on the provider side (decline codes 01, 06, 18), or callbacks that never arrive.
- **Configuration**: anti-fraud rules, limits or unsupported operations (03, 07, 08, 25), 3-D Secure required by config (05), many `invalid` callbacks or `unknown_merchant` lines (a wrong callback URL or body).
- **Merchant code**: requests without 3-D Secure where it's needed (12), bad payment data (19, sometimes 15), or `stale`/`unexpected` callbacks that point at the merchant's own status handling.
- **Bank or customer decision (nobody's bug)**: insufficient funds, card limits, bank declines, cancellations, 3-D Secure failures (02, 04, 10, 11, 13, 14, 16, 17).

A payment stuck in NEW or IN_PROGRESS for over an hour usually means the customer abandoned it or a later callback was lost; check the log for a later status before blaming anyone. A `stale` callback is normal retry noise; an `unexpected` one deserves a closer look. An `unexpected` line with `note=other_merchant` means a payment ID arrived on another merchant's path (a callback URL set up wrong, or merchant code mixing merchants); `note=invalid_amount` or `note=invalid_currency` points at the data the merchant sent.

Decline codes, for reference:

| Code | Meaning | Likely owner | Retry? |
|---|---|---|---|
| 01 | System malfunction | Platform | Later |
| 02 | Cancelled by customer | Customer | No |
| 03 | Declined by anti-fraud | Configuration (risk rules) | No |
| 04 | Declined by 3-D Secure | Customer or bank | Only with a new 3-D Secure check |
| 05 | Only 3-D Secure transactions allowed | Configuration, or merchant code sending without 3-D Secure | With 3-D Secure |
| 06 | 3-D Secure availability unknown | Platform or provider | Later |
| 07 | Limit reached | Configuration | Not until limits change |
| 08 | Operation not supported | Configuration | No |
| 10 | Declined by bank (no reason) | Bank or customer | Another card |
| 11 | Common decline by bank | Bank or customer | Another card |
| 12 | Soft decline: 3-D Secure authentication required | Merchant code must support 3-D Secure | With 3-D Secure |
| 13 | Insufficient funds | Customer | Later or another card |
| 14 | Card limit reached | Customer | Later or another card |
| 15 | Incorrect card data | Customer typo or merchant code | After fixing the data |
| 16 | Declined by bank's anti-fraud | Bank | No |
| 17 | Bank's malfunction | Bank or provider | Later |
| 18 | Connection problem | Platform or provider | Later |
| 19 | Incorrect payment data | Merchant code | After fixing the request |
| 25 | Payment method's maximum amount exceeded | Configuration or payment method | With a lower amount |

An unknown code is worth reporting as such, not guessing.

## 5. Write the note

Keep it short, in this shape:

```
## Diagnosis: <ID>

**Symptom:** one or two sentences on what is wrong (or "nothing looks wrong").
**Evidence:**
- <query file>: the rows that matter, quoted with their key columns (payment IDs, codes, counts, rates).
- logs/callbacks.log:<line>: the log lines that matter, quoted.
**Likely layer:** platform | configuration | merchant code | bank or customer decision — and why.
**Next step:** one concrete action and who takes it.
```

Cite only rows and log lines you actually read in this run. If the evidence is thin, say so rather than guessing.
