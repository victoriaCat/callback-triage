# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

A small Spring Boot service that receives payment provider callbacks (webhooks), stores every callback in SQLite, and ships with diagnostic SQL (`sql/`), a Python test sender (`send_callback.py`) and a Claude Code skill (`.claude/skills/diagnose/SKILL.md`, the `/diagnose` command) that diagnoses callback problems from the database and the app log. Use made-up data only: no real merchant data, card data or callback secrets anywhere in the repo.

## Build and test

Java 21, Maven via the wrapper (Spring Boot 4.2, `sqlite-jdbc`).

```bash
./mvnw test                                        # all tests
./mvnw test -Dtest=CallbackTriageApplicationTests  # one test class
./mvnw test -Dtest=CallbackTriageApplicationTests#contextLoads   # one test method
./mvnw spring-boot:run                             # run the receiver on :8080
./mvnw package                                     # build the jar into target/
```

There is no separate lint step. For a failing test run, use the `java-test-fixer` subagent (`.claude/agents/java-test-fixer.md`).

## Configuration and SQLite

- Configuration lives in `src/main/resources/application.yaml`. The datasource is `jdbc:sqlite:callbacks.db` in the working directory; `*.db` is git-ignored.
- Spring Boot does not treat SQLite as an embedded database, so `schema.sql` only runs with `spring.sql.init.mode: always`. Write the schema with `CREATE TABLE IF NOT EXISTS`.
- SQLite allows one writer at a time. Keep the Hikari pool at `maximum-pool-size: 1` (or enable WAL mode) so concurrent callbacks don't fail with "database is locked".
- Tests must not touch the real `callbacks.db` or `logs/callbacks.log`. Every Spring test extends `TestDatabase`, which points the datasource at its own SQLite file under `target/test-databases/` (`@DynamicPropertySource`; not a JUnit `@TempDir`, because Spring keeps the file open between test classes and Windows can't delete open files) and turns on the `test` profile with `@ActiveProfiles("test")`.
- `src/test/resources/application-test.yaml` holds test-only settings; today it sets `logging.file.name` to empty, so tests log to the console only. Put new test-only config there, not in `src/main/resources/application.yaml`.
- Callback secrets (stretch: signature check) come from per-merchant env vars, never from git.

## Receiver rules

These come from the payment provider's callback and transaction life cycle docs.

- Endpoint `POST /callbacks/{merchantId}`; the path identifies the test merchant. Read the body as raw bytes (`@RequestBody byte[] body`) and keep them for the signature check, then parse the JSON, ignoring unknown fields.
- `refund_data` present means a refund callback, otherwise a payment callback. Never read `payment_data.status` from a refund callback (there `payment_data` holds only `id` and `remaining_amount`). In the core, refund and other callbacks are only stored in `callback_events` with outcome `logged`.
- For a payment callback, upsert `payments` by `payment_data.id` and insert one `callback_events` row for every callback. A callback without `payment_data.id` or `payment_data.status` is stored as `logged` and must not crash the receiver.
- Order comes from the status, not a timestamp (the callback has no `updated` field). Compare the incoming status with the stored one:
  - reachable by following the moves forward (steps may be skipped) → `applied`;
  - one the stored status could have come from → `stale`, stored status kept;
  - anything else → `unexpected`, stored status kept;
  - the same status again → `applied` (or `duplicate` once that stretch item exists).
- Always reply `200` with body `OK` for an accepted callback, whatever its outcome; the provider retries anything else for about 37 hours. (Stretch: a bad signature returns `401` and is recorded as `rejected`.)
- A merchant ID not listed under `callback-triage.merchants` in `application.yaml` gets `404` and nothing is stored.
- A body that isn't valid callback JSON is stored as `callback_type` `other`, outcome `invalid`, gets `400`, and its first 200 bytes are logged.
- A status the receiver doesn't know maps to `PaymentStatus.UNKNOWN`: outcome `unexpected`, stored status kept, `200 OK`, a warning logged, and no payment created if none is stored. Records keep `status` as a String; `payments.status` always holds the standard upper-case name, while `callback_events.status` keeps the callback's own spelling.
- A payment ID already stored under another merchant is `unexpected` (log `note=other_merchant`) and never changes that payment; lookups and updates are by payment ID and merchant.
- Reading the stored status, classifying, upserting the payment and inserting the event happen in one `@Transactional` method (`CallbackService.process`).
- Times: insert every time as `datetime(:value)` and compare as `datetime(col)`. Callback times arrive as ISO-8601 text with `T` and `Z`, which doesn't compare correctly with `datetime('now')` as plain strings.
- Log one line per callback with callback type, merchant ID, payment ID (or refund ID), status and outcome, then `code=<decline_code>` when a payment callback has one, before any `note=`. `/diagnose` reads these lines, so keep the format stable.
- Amounts are decimal text in SQLite and `BigDecimal` in Java, never `double`.
- A new payment needs a positive amount with at most 3 decimals and 15 whole digits, and a three-letter upper-case currency (`PaymentChecks`). Otherwise the callback is `logged` with `note=invalid_amount` or `note=invalid_currency` and no payment is created.
- Don't store the `customer` block (email, phone, IP) or the cardholder name.

Allowed status moves:

| Stored status | Can move to |
|---|---|
| NEW | IN_PROGRESS, DECLINED |
| IN_PROGRESS | AUTHORIZED, DECLINED |
| AUTHORIZED | COMPLETED, VOIDED |
| COMPLETED | PARTIALLY_REFUNDED, REFUNDED, CHARGED_BACK |
| PARTIALLY_REFUNDED | REFUNDED, PARTIALLY_REFUNDED |
| CHARGED_BACK | CHARGEBACK_RESOLVED |
| DECLINED, VOIDED, REFUNDED, CHARGEBACK_RESOLVED | final |
| CANCELLED, TERMINATED | assumed final, reachable from NEW, IN_PROGRESS or AUTHORIZED |

There is no CONFIRMED status in callbacks; the sandbox's "CONFIRMED" means COMPLETED.

## Database

Two core tables: `payments` (one row per `payment_data.id`, latest status by the life cycle) and `callback_events` (one row per received callback, with `outcome` and `signature_valid`, which stays 1 until the signature check exists). Stretch tables: `refunds` and `decline_codes`. Diagnostic queries in `sql/` group declines by `decline_code`, never by `decline_reason` (the bank's free text varies).

## Python sender

`send_callback.py` builds JSON shaped like the provider's payment callback and must send exactly the bytes it built (`data=body.encode()`, not `json=`), so signatures over the raw body stay valid.
