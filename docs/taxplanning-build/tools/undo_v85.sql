-- The way back from V85 (W-796 to W-799, D-1753). Restore the old rows and status values from backup.
-- Stop the app first and run in one transaction: psql --single-transaction -v ON_ERROR_STOP=1 -f undo_v85.sql
-- Removing the history row lets a later version apply V85 again. Tested by SchemaPerModuleIntegrationTest.

CREATE TABLE portfolio.held_trades (
    id                  VARCHAR(255)     PRIMARY KEY,
    email               TEXT             NOT NULL,
    status              TEXT             NOT NULL,
    source              TEXT             NOT NULL,
    trade_flow          TEXT             NOT NULL,
    reason              TEXT             NOT NULL,
    resembles_id        TEXT,
    file_name           TEXT,
    file_row            INTEGER,
    idempotency_key     TEXT,
    stock_code          TEXT             NOT NULL,
    stock_name          TEXT,
    broker_name         TEXT             NOT NULL,
    transaction_type    TEXT             NOT NULL,
    quantity            DOUBLE PRECISION NOT NULL,
    price               DOUBLE PRECISION NOT NULL,
    transaction_date    DATE             NOT NULL,
    executed_at         TIMESTAMP(6),
    unit_decimals       INTEGER,
    asset_request_json  TEXT             NOT NULL,
    created_by          TEXT,
    updated_by          TEXT,
    created_at          TIMESTAMP(6),
    updated_at          TIMESTAMP(6),
    account_holder_id   VARCHAR(255)     NOT NULL
);
CREATE UNIQUE INDEX held_trade_key_idx ON portfolio.held_trades (email, idempotency_key);
CREATE INDEX held_trade_holder_idx ON portfolio.held_trades (email, stock_code, broker_name, account_holder_id, status);

CREATE TABLE portfolio.lastly_performed_corporate_action (
    id          VARCHAR(255) PRIMARY KEY,
    email       TEXT         NOT NULL,
    stock_code  TEXT,
    asset_type  TEXT,
    action_type TEXT,
    action_date DATE,
    broker_name TEXT,
    created_by  TEXT,
    updated_by  TEXT,
    created_at  TIMESTAMP(6),
    updated_at  TIMESTAMP(6)
);
CREATE INDEX lastly_performed_corporate_action_email_idx ON portfolio.lastly_performed_corporate_action (email);

ALTER TABLE portfolio.transactions ADD COLUMN status TEXT;

DELETE FROM wealthlens.flyway_schema_history WHERE version = '85';
