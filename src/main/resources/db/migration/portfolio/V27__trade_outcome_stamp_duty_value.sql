-- W-088g6: a land or building sale's stamp duty value (2025 s.78(1); 1961 s.50C(1)), which the tax side compares with
-- the price. Nullable: other assets have none, and a property sale stored before V27 was entered without it.
ALTER TABLE portfolio.trade_outcomes
    ADD COLUMN IF NOT EXISTS stamp_duty_value DOUBLE PRECISION;
