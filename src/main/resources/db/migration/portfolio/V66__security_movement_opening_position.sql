ALTER TABLE portfolio.security_movements
    ADD COLUMN acquisition_date DATE,
    ADD COLUMN acquisition_date_bound TEXT,
    ADD COLUMN acquisition_mode TEXT,
    ADD COLUMN opening_source TEXT;
