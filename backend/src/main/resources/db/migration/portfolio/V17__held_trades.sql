-- W-440e1, W-440e2 (D-1063 C16 C17, D-1064, D-1065): a trade held for the owner's answer instead of recorded — a broker-import row
-- resembling a trade entered by hand, or a trade entered by hand (V2, V1, the template upload) resembling an imported one — and every
-- later row of that stock, broker and holder in its file, waiting behind it, so no sale takes a lot out of FIFO order. HELD and
-- WAITING rows are open; SAME_TRADE keeps the key of a row the owner named a trade already recorded, so the file sent again records
-- nothing. asset_request_json is the request it is recorded through, by trade_flow; the columns beside it are what is matched and
-- shown, stock_code and stock_name kept current by a name change.
CREATE TABLE held_trades (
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
    account_holder      TEXT             NOT NULL,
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
    updated_at          TIMESTAMP(6)
);
CREATE UNIQUE INDEX held_trade_key_idx ON held_trades (email, idempotency_key);
CREATE INDEX held_trade_stock_idx ON held_trades (email, stock_code, broker_name, account_holder, status);
