-- W-582 (D-1491, D-1492): how the previous owner acquired a share (ON_EXCHANGE, ALLOTMENT, PREFERENTIAL_ISSUE,
-- OFF_MARKET, WHILE_DELISTED, UNSTATED), nullable on movements, lots and sale rows. Re-running changes nothing.
ALTER TABLE portfolio.security_movements
    ADD COLUMN IF NOT EXISTS previous_owner_acquisition TEXT;

ALTER TABLE portfolio.assets
    ADD COLUMN IF NOT EXISTS previous_owner_acquisition TEXT;

ALTER TABLE portfolio.trade_outcomes
    ADD COLUMN IF NOT EXISTS previous_owner_acquisition TEXT;
