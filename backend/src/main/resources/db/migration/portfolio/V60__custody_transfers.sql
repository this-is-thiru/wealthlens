-- W-525a: own-account inter-broker custody transfers. Additive: two new tables and their indexes, no backfill.
CREATE TABLE portfolio.custody_transfers (
    id                    VARCHAR(255) PRIMARY KEY,
    email                 TEXT             NOT NULL,
    account_holder_id     VARCHAR(255)     NOT NULL,
    from_broker           TEXT             NOT NULL,
    to_broker             TEXT             NOT NULL,
    asset_type            TEXT             NOT NULL,
    stock_code            TEXT             NOT NULL,
    stock_name            TEXT,
    isin                  VARCHAR(12),
    quantity              DOUBLE PRECISION NOT NULL,
    transfer_date         DATE             NOT NULL,
    dp_charge             DOUBLE PRECISION NOT NULL DEFAULT 0,
    notes                 TEXT,
    voided                BOOLEAN          NOT NULL DEFAULT FALSE,
    created_by            TEXT,
    updated_by            TEXT,
    created_at            TIMESTAMP(6),
    updated_at            TIMESTAMP(6)
);
CREATE INDEX custody_transfer_user_idx
    ON portfolio.custody_transfers (email, account_holder_id, stock_code, voided);

CREATE TABLE portfolio.custody_transfer_lots (
    id                        VARCHAR(255)     PRIMARY KEY,
    transfer_id               VARCHAR(255)     NOT NULL REFERENCES portfolio.custody_transfers(id) ON DELETE CASCADE,
    source_lot_id             VARCHAR(255)     NOT NULL,
    destination_lot_id        VARCHAR(255)     NOT NULL,
    moved_quantity            DOUBLE PRECISION NOT NULL,
    original_acquisition_date DATE             NOT NULL,
    unit_cost                 DOUBLE PRECISION NOT NULL,
    allocated_broker_charges  DOUBLE PRECISION NOT NULL DEFAULT 0,
    allocated_misc_charges    DOUBLE PRECISION NOT NULL DEFAULT 0,
    buy_charge_breakup_json   TEXT,
    acquisition_mode          TEXT,
    corporate_actions_json    TEXT
);
CREATE INDEX custody_transfer_lot_transfer_idx ON portfolio.custody_transfer_lots (transfer_id);
CREATE INDEX custody_transfer_lot_destination_idx ON portfolio.custody_transfer_lots (destination_lot_id);
