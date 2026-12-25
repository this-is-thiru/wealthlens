-- W-088g6b (D-1215): the agreement that fixed a property sale's price before its registration, as entered (date, stamp
-- duty value on that date, payments with date and mode; JSON), which the tax side decides whether to take. Nullable: a
-- row written before this, and a sale entered without one, reads as none.
ALTER TABLE portfolio.trade_outcomes ADD COLUMN IF NOT EXISTS agreement_json TEXT;
