-- W-737 (D-1719): what a sale found short of shares was short of, until now only in its sentence. A row held before has none of these
-- until it is checked again.
ALTER TABLE portfolio.pending_trades
    ADD COLUMN held_quantity DOUBLE PRECISION,
    ADD COLUMN missing_from  DATE,
    ADD COLUMN missing_to    DATE;
