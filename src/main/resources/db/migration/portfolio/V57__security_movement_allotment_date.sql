-- ESOP allotment or transfer and depository credit can fall on different days (W-540n1).
-- Existing rows remain unknown until their owner supplies the date.
ALTER TABLE portfolio.security_movements ADD COLUMN allotment_or_transfer_date DATE;
