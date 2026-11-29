-- 3. The top five decline codes for one merchant over the last 7 days.
-- Grouped by decline_code, not decline_reason: the reason is the bank's own text and its wording varies.
-- Required parameter: :merchant_id
SELECT decline_code,
       COUNT(*)                                          AS declines,
       ROUND(100.0 * COUNT(*) / SUM(COUNT(*)) OVER (), 1) AS share_pct,
       MIN(decline_reason)                               AS example_reason
FROM payments
WHERE merchant_id = :merchant_id
  AND status = 'DECLINED'
  AND datetime(created_at) >= datetime('now', '-7 days')
GROUP BY decline_code
ORDER BY declines DESC, decline_code
LIMIT 5;
