-- Times are stored in SQLite's datetime() format ('YYYY-MM-DD HH:MM:SS', UTC).
-- Insert them as datetime(:value) and compare them as datetime(col).

CREATE TABLE IF NOT EXISTS payments (
  id                    TEXT PRIMARY KEY,   -- payment_data.id
  merchant_id           TEXT NOT NULL,      -- from the path /callbacks/{merchantId}
  merchant_order_id     TEXT,               -- merchant_order.id
  payment_method        TEXT,               -- payment_method, e.g. BANKCARD
  status                TEXT NOT NULL,      -- payment_data.status, latest by the life cycle
  decline_code          TEXT,               -- payment_data.decline_code (declines only)
  decline_reason        TEXT,               -- payment_data.decline_reason: the bank's text, wording varies
  amount                TEXT NOT NULL,      -- payment_data.amount as decimal text
  currency              TEXT NOT NULL,      -- payment_data.currency (ISO 4217)
  card_brand            TEXT,               -- card_account.card_brand
  issuing_country_code  TEXT,               -- card_account.issuing_country_code
  rrn                   TEXT,               -- payment_data.rrn (cards only)
  arn                   TEXT,               -- payment_data.arn (cards only, may arrive in a later callback)
  created_at            TEXT NOT NULL,      -- payment_data.created
  callback_time         TEXT NOT NULL       -- callback_time of the last applied callback
);

CREATE TABLE IF NOT EXISTS callback_events (
  id                 INTEGER PRIMARY KEY,
  callback_type      TEXT NOT NULL,         -- payment | refund | other
  merchant_id        TEXT NOT NULL,
  payment_id         TEXT,                  -- payment_data.id (in a refund callback: the refunded payment)
  refund_id          TEXT,                  -- refund_data.id
  merchant_order_id  TEXT,                  -- merchant_order.id
  status             TEXT,                  -- payment_data.status or refund_data.status
  callback_time      TEXT,                  -- the callback's own callback_time
  received_at        TEXT NOT NULL,
  signature_valid    INTEGER NOT NULL DEFAULT 1,
  outcome            TEXT NOT NULL          -- applied | stale | unexpected | logged | invalid
);

CREATE INDEX IF NOT EXISTS callback_events_payment ON callback_events (payment_id);
CREATE INDEX IF NOT EXISTS callback_events_merchant ON callback_events (merchant_id, received_at);
