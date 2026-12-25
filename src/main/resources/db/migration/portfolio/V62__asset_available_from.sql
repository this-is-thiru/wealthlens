-- W-574: the date a lot became available for sale when it arrived after its acquisition date. Null means its own date.
-- Existing lots made by IPO, ESOP, gift or family-transfer movements take their movement's credit date.
ALTER TABLE portfolio.assets ADD COLUMN available_from DATE;

UPDATE portfolio.assets a
SET available_from = m.movement_date
FROM portfolio.security_movements m
WHERE a.available_from IS NULL
  AND m.reason_code IN ('IPO_CREDIT', 'ESOP_CREDIT', 'GIFT', 'FAMILY_TRANSFER')
  AND a.buy_transaction_ids_json IS NOT NULL
  AND a.buy_transaction_ids_json::jsonb @> jsonb_build_array(m.id);
