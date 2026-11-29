-- 4. Payments with stale or unexpected callbacks, next to the status that was kept.
-- Optional parameter: :merchant_id (leave unset for all merchants).
SELECT e.merchant_id,
       e.payment_id,
       p.status         AS stored_status,
       e.status         AS callback_status,
       e.outcome,
       e.callback_time,
       e.received_at,
       e.id             AS event_id
FROM callback_events e
LEFT JOIN payments p ON p.id = e.payment_id
WHERE e.outcome IN ('stale', 'unexpected')
  AND (:merchant_id IS NULL OR e.merchant_id = :merchant_id)
ORDER BY datetime(e.received_at) DESC, e.id DESC;
