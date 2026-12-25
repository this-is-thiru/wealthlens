-- W-088g8 (D-1214): a land or building sale's fair market value on a date and, where available, its stamp-duty value on
-- that date, as entered; the tax side decides whether the value is taken as the cost of acquisition (2025 s.90(9)(a),
-- (10); 1961 s.55(2)(b)(i) and its proviso). NULL on every other row and on sales stored before this.
ALTER TABLE portfolio.trade_outcomes ADD COLUMN IF NOT EXISTS valuation_date DATE;
ALTER TABLE portfolio.trade_outcomes ADD COLUMN IF NOT EXISTS valuation_fair_market_value DOUBLE PRECISION;
ALTER TABLE portfolio.trade_outcomes ADD COLUMN IF NOT EXISTS valuation_stamp_duty_value DOUBLE PRECISION;
