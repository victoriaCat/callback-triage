-- 2. Approval rate per merchant over the last 7 days.
-- Approved means the issuer said yes at some point, even if the money was later voided, refunded or charged back.
-- Unfinished and cancelled payments are left out: a cancellation isn't the bank's decision.
SELECT merchant_id,
       COUNT(*)                                                       AS decided_payments,
       SUM(CASE WHEN status = 'DECLINED' THEN 1 ELSE 0 END)           AS declined,
       ROUND(100.0 * SUM(CASE WHEN status IN ('AUTHORIZED', 'COMPLETED', 'PARTIALLY_REFUNDED', 'REFUNDED',
                                              'VOIDED', 'CHARGED_BACK', 'CHARGEBACK_RESOLVED')
                              THEN 1 ELSE 0 END) / COUNT(*), 1)       AS approval_rate_pct
FROM payments
WHERE datetime(created_at) >= datetime('now', '-7 days')
  AND status NOT IN ('NEW', 'IN_PROGRESS', 'CANCELLED')
GROUP BY merchant_id
ORDER BY approval_rate_pct;
