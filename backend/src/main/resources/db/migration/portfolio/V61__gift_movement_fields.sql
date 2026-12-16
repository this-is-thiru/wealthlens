-- W-526: gift and family-transfer facts on security movements. Additive nullable columns, no backfill.
ALTER TABLE portfolio.security_movements ADD COLUMN previous_owner_acquisition_date DATE;
ALTER TABLE portfolio.security_movements ADD COLUMN counterparty_holder_id VARCHAR(255);
