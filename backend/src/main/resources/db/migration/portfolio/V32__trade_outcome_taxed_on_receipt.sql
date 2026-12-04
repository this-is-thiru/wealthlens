-- W-453b (D-1219): the amount taxed as a property's seller's income when they received it, as entered, which the tax
-- side decides whether to take into its cost of acquisition (2025 s.73(1) Table Sl. 17; 1961 s.49(4)). Nullable: a row
-- written before this, and a sale entered without one, reads as none.
ALTER TABLE portfolio.trade_outcomes ADD COLUMN IF NOT EXISTS taxed_on_receipt DOUBLE PRECISION;
