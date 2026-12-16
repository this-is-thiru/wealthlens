-- W-575 review: an undone whole-lot transfer restores the source lot's availability, allocated charges and breakdown;
-- and existing demerged and converted lots take their credit date as available_from (design 9).
-- Additive nullable columns and an idempotent fill, no other change.
ALTER TABLE portfolio.custody_transfer_lots ADD COLUMN source_available_from DATE;
ALTER TABLE portfolio.custody_transfer_lots ADD COLUMN source_allocated_buy_charges DOUBLE PRECISION;
ALTER TABLE portfolio.custody_transfer_lots ADD COLUMN source_allocated_buy_misc_charges DOUBLE PRECISION;

UPDATE portfolio.assets a
SET available_from = t.transaction_date
FROM portfolio.transactions t
WHERE a.available_from IS NULL
  AND a.buy_transaction_ids_json IS NOT NULL
  AND t.id = (a.buy_transaction_ids_json::jsonb ->> 0)
  AND t.transaction_type = 'BUY'
  AND t.corporate_action IN ('DEMERGER', 'MERGER', 'CONSOLIDATION_WITH_CASH', 'SCHEME_MERGER',
                             'SEGREGATED_PORTFOLIO', 'RIGHTS_ENTITLEMENT', 'PARTLY_PAID_CALL');
