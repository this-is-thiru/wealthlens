-- W-474: store the split buy-charge breakdown on a demerged lot (and its reduced parent) so
-- selling either deducts its apportioned share by code (1961 s.49(2C)-(2D); 2025 s.73(1) Sl. 14-15).
ALTER TABLE portfolio.assets
    ADD COLUMN IF NOT EXISTS buy_charge_breakup_json TEXT;
