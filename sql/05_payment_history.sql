-- 5. Every callback for one payment, oldest first, with the payment's current row (used by /diagnose).
-- Required parameter: :payment_id
SELECT e.id            AS event_id,
       e.callback_type,
       e.status        AS callback_status,
       e.outcome,
       e.callback_time,
       e.received_at,
       p.status        AS stored_status,
       p.decline_code,
       p.decline_reason
FROM callback_events e
LEFT JOIN payments p ON p.id = e.payment_id
WHERE e.payment_id = :payment_id
ORDER BY e.id;
