-- 1. Payments stuck in NEW or IN_PROGRESS for more than an hour.
-- Optional parameter: :merchant_id (leave unset for all merchants).
SELECT p.merchant_id,
       p.id                                                          AS payment_id,
       p.merchant_order_id,
       p.status,
       p.created_at,
       p.callback_time                                               AS last_callback_time,
       CAST((julianday('now') - julianday(p.created_at)) * 24 * 60 AS INTEGER) AS minutes_since_created
FROM payments p
WHERE p.status IN ('NEW', 'IN_PROGRESS')
  AND datetime(p.created_at) < datetime('now', '-1 hour')
  AND (:merchant_id IS NULL OR p.merchant_id = :merchant_id)
ORDER BY datetime(p.created_at);
