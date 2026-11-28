-- W-440e1 (D-1063 C16 C17, D-1064): a broker-import row that resembles a trade entered by hand is held for the owner's answer
-- instead of recorded, and every later row of that stock, broker and holder in the file waits behind it, so no sale takes a lot
-- out of FIFO order. HELD and WAITING rows are open; SAME_TRADE keeps the key of a row the owner named a trade already recorded,
-- so the file sent again records nothing. Columns mirror the V2 request the row is recorded through.
CREATE TABLE held_trades (
    id                VARCHAR(255)     PRIMARY KEY,
    email             TEXT             NOT NULL,
    status            TEXT             NOT NULL,
    reason            TEXT             NOT NULL,
    resembles_id      TEXT,
    file_name         TEXT,
    file_row          INTEGER          NOT NULL,
    idempotency_key   TEXT             NOT NULL,
    stock_code        TEXT             NOT NULL,
    stock_name        TEXT,
    exchange_name     TEXT,
    broker_name       TEXT             NOT NULL,
    account_holder    TEXT             NOT NULL,
    account_type      TEXT,
    asset_type        TEXT             NOT NULL,
    transaction_type  TEXT             NOT NULL,
    quantity          DOUBLE PRECISION NOT NULL,
    price             DOUBLE PRECISION NOT NULL,
    transaction_date  DATE             NOT NULL,
    order_id          TEXT,
    executed_at       TIMESTAMP(6)     NOT NULL,
    unit_decimals     INTEGER,
    created_by        TEXT,
    updated_by        TEXT,
    created_at        TIMESTAMP(6),
    updated_at        TIMESTAMP(6)
);
CREATE UNIQUE INDEX held_trade_key_idx ON held_trades (email, idempotency_key);
CREATE INDEX held_trade_stock_idx ON held_trades (email, stock_code, broker_name, account_holder, status);
