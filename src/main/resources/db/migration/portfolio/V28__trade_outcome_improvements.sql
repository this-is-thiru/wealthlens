-- W-088g7 (D-1213): a property sale's improvements as entered (date and cost, JSON), which the tax side decides whether
-- to deduct as a cost of improvement. Nullable: a row written before this reads as none.
ALTER TABLE portfolio.trade_outcomes ADD COLUMN IF NOT EXISTS improvements_json TEXT;
