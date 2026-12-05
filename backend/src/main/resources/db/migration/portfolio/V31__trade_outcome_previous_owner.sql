-- W-226 (D-1216): the previous owner of a property its seller received by gift, will or inheritance, as entered (the date
-- they acquired it, their cost, expenses and improvements; JSON), which the tax side decides whether to take (2025 s.73(1)
-- Table Sl. 1; 1961 s.49(1)). Nullable: a row written before this, and a purchase, reads as none.
ALTER TABLE portfolio.trade_outcomes ADD COLUMN IF NOT EXISTS previous_owner_json TEXT;
