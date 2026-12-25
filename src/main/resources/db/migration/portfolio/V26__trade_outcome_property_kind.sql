-- W-088i4: distinguish a residential house (excluded as original asset under 2025 s.86(1) / 1961 s.54F(1))
-- from other land or building (plot, commercial property). Nullable for non-property rows and pre-V26 rows.
ALTER TABLE portfolio.trade_outcomes
    ADD COLUMN IF NOT EXISTS property_kind VARCHAR(32);
