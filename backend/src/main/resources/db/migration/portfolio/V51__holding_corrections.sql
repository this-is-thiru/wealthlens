-- W-540d2b (W-540d2): one row per holding key a rebuild changed, so what a rebuild did is readable and auditable.
-- A key is one user's stock at one broker for one account holder (W-540 C3). The before and after figures are the
-- rebuild's own (HoldingRebuildResult); nothing here is re-priced. created_by/created_at are the who and when.
CREATE TABLE portfolio.holding_corrections (
    id                        VARCHAR(255)     PRIMARY KEY,
    email                     TEXT             NOT NULL,
    account_holder_id         TEXT             NOT NULL,
    stock_code                TEXT             NOT NULL,
    broker_name               TEXT             NOT NULL,
    from_date                 DATE             NOT NULL,
    quantity_before           DOUBLE PRECISION NOT NULL,
    quantity_after            DOUBLE PRECISION NOT NULL,
    realised_gain_before_json TEXT             NOT NULL,
    realised_gain_after_json  TEXT             NOT NULL,
    created_by                TEXT,
    updated_by                TEXT,
    created_at                TIMESTAMP(6),
    updated_at                TIMESTAMP(6)
);
CREATE INDEX holding_correction_user_idx
    ON portfolio.holding_corrections (email, account_holder_id, created_at);
