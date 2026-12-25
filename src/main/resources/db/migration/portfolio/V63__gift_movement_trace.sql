-- W-576: gift credits name the giver's lot and their debit, and carry the gift's share of the lot's charges and breakdown.
-- Additive nullable columns, no backfill.
ALTER TABLE portfolio.security_movements ADD COLUMN counterparty_lot_id VARCHAR(255);
ALTER TABLE portfolio.security_movements ADD COLUMN counterparty_movement_id VARCHAR(255);
ALTER TABLE portfolio.security_movements ADD COLUMN misc_charges DOUBLE PRECISION;
ALTER TABLE portfolio.security_movements ADD COLUMN buy_charge_breakup_json TEXT;
