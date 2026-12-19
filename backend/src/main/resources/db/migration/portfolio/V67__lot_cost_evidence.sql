-- W-586c (D-1429 C1): every lot and sale row carries what its cost rests on (COMPLETE, STATED_OPENING, UNKNOWN_COST)
-- and whether its acquisition date is EXACT or ON_OR_BEFORE. Marks openings already stored (lot id = movement id;
-- sale row source_buy_lot_id = movement id). Re-running changes nothing.
ALTER TABLE portfolio.assets
    ADD COLUMN IF NOT EXISTS cost_evidence TEXT NOT NULL DEFAULT 'COMPLETE',
    ADD COLUMN IF NOT EXISTS acquisition_date_bound TEXT NOT NULL DEFAULT 'EXACT';

ALTER TABLE portfolio.trade_outcomes
    ADD COLUMN IF NOT EXISTS cost_evidence TEXT NOT NULL DEFAULT 'COMPLETE',
    ADD COLUMN IF NOT EXISTS acquisition_date_bound TEXT NOT NULL DEFAULT 'EXACT';

UPDATE portfolio.assets a
SET cost_evidence = CASE
        WHEN m.unit_cost IS NULL AND m.total_cost IS NULL THEN 'UNKNOWN_COST'
        ELSE 'STATED_OPENING'
    END,
    acquisition_date_bound = COALESCE(m.acquisition_date_bound, 'EXACT')
FROM portfolio.security_movements m
WHERE a.id = m.id
  AND a.email = m.email
  AND m.reason_code = 'OPENING_POSITION'
  AND m.voided = FALSE
  AND (
      a.cost_evidence IS DISTINCT FROM CASE
          WHEN m.unit_cost IS NULL AND m.total_cost IS NULL THEN 'UNKNOWN_COST'
          ELSE 'STATED_OPENING'
      END
      OR a.acquisition_date_bound IS DISTINCT FROM COALESCE(m.acquisition_date_bound, 'EXACT')
  );

UPDATE portfolio.trade_outcomes o
SET cost_evidence = CASE
        WHEN m.unit_cost IS NULL AND m.total_cost IS NULL THEN 'UNKNOWN_COST'
        ELSE 'STATED_OPENING'
    END,
    acquisition_date_bound = COALESCE(m.acquisition_date_bound, 'EXACT')
FROM portfolio.security_movements m
WHERE o.source_buy_lot_id = m.id
  AND o.email = m.email
  AND m.reason_code = 'OPENING_POSITION'
  AND m.voided = FALSE
  AND (
      o.cost_evidence IS DISTINCT FROM CASE
          WHEN m.unit_cost IS NULL AND m.total_cost IS NULL THEN 'UNKNOWN_COST'
          ELSE 'STATED_OPENING'
      END
      OR o.acquisition_date_bound IS DISTINCT FROM COALESCE(m.acquisition_date_bound, 'EXACT')
  );
