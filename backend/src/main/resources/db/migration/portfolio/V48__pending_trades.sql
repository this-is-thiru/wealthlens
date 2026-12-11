-- W-540b1 (C1): one pending_trades store replacing held_trades and transactions(status = 'TEMPORARY').
-- Migrates existing rows from both sources idempotently (ON CONFLICT (id) DO NOTHING) and deletes
-- migrated TEMPORARY rows from portfolio.transactions. portfolio.held_trades stays read-only until W-540m.
CREATE TABLE portfolio.pending_trades (
    id                          VARCHAR(255)     PRIMARY KEY,
    email                       TEXT             NOT NULL,
    status                      TEXT             NOT NULL,
    reason_code                 TEXT             NOT NULL,
    reason                      TEXT             NOT NULL,
    resembles_id                TEXT,
    group_id                    TEXT,
    source                      TEXT             NOT NULL,
    trade_flow                  TEXT             NOT NULL,
    file_name                   TEXT,
    file_row                    INTEGER,
    idempotency_key             TEXT,
    stock_code                  TEXT             NOT NULL,
    stock_name                  TEXT,
    asset_type                  TEXT,
    broker_name                 TEXT             NOT NULL,
    account_holder_id           TEXT             NOT NULL,
    transaction_type            TEXT             NOT NULL,
    quantity                    DOUBLE PRECISION NOT NULL,
    price                       DOUBLE PRECISION NOT NULL,
    transaction_date            DATE             NOT NULL,
    executed_at                 TIMESTAMP(6),
    unit_decimals               INTEGER,
    asset_request_json          TEXT,
    resolution                  TEXT,
    resolved_by                 TEXT,
    resolved_at                 TIMESTAMP(6),
    resolution_note             TEXT,
    resolution_corrections_json TEXT,
    created_by                  TEXT,
    updated_by                  TEXT,
    created_at                  TIMESTAMP(6),
    updated_at                  TIMESTAMP(6)
);

CREATE UNIQUE INDEX pending_trade_key_idx
    ON portfolio.pending_trades (email, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
CREATE INDEX pending_trade_key_status_idx
    ON portfolio.pending_trades (email, stock_code, broker_name, account_holder_id, status);
CREATE INDEX pending_trade_group_idx
    ON portfolio.pending_trades (email, group_id)
    WHERE group_id IS NOT NULL;

INSERT INTO portfolio.pending_trades (
    id, email, status, reason_code, reason, resembles_id, group_id,
    source, trade_flow, file_name, file_row, idempotency_key,
    stock_code, stock_name, asset_type, broker_name, account_holder_id,
    transaction_type, quantity, price, transaction_date, executed_at,
    unit_decimals, asset_request_json,
    resolution, resolved_by, resolved_at, resolution_note, resolution_corrections_json,
    created_by, updated_by, created_at, updated_at
)
SELECT
    h.id,
    h.email,
    CASE WHEN h.status = 'SAME_TRADE' THEN 'SAME_TRADE' ELSE 'PENDING' END,
    CASE
        WHEN h.status = 'WAITING' THEN 'WAITING_BEHIND'
        WHEN h.status = 'SAME_TRADE' OR h.resembles_id IS NOT NULL THEN 'RESEMBLES_RECORDED'
        ELSE 'REFUSED_ON_RELEASE'
    END,
    h.reason,
    h.resembles_id,
    NULL,
    h.source,
    h.trade_flow,
    h.file_name,
    h.file_row,
    h.idempotency_key,
    h.stock_code,
    h.stock_name,
    NULLIF(h.asset_request_json::jsonb ->> 'assetType', ''),
    h.broker_name,
    h.account_holder_id,
    h.transaction_type,
    h.quantity,
    h.price,
    h.transaction_date,
    h.executed_at,
    h.unit_decimals,
    h.asset_request_json,
    CASE WHEN h.status = 'SAME_TRADE' THEN 'SAME_TRADE' ELSE NULL END,
    CASE WHEN h.status = 'SAME_TRADE' THEN h.updated_by ELSE NULL END,
    CASE WHEN h.status = 'SAME_TRADE' THEN h.updated_at ELSE NULL END,
    NULL,
    NULL,
    h.created_by,
    h.updated_by,
    h.created_at,
    h.updated_at
FROM portfolio.held_trades h
ON CONFLICT (id) DO NOTHING;

INSERT INTO portfolio.pending_trades (
    id, email, status, reason_code, reason, resembles_id, group_id,
    source, trade_flow, file_name, file_row, idempotency_key,
    stock_code, stock_name, asset_type, broker_name, account_holder_id,
    transaction_type, quantity, price, transaction_date, executed_at,
    unit_decimals, asset_request_json,
    resolution, resolved_by, resolved_at, resolution_note, resolution_corrections_json,
    created_by, updated_by, created_at, updated_at
)
SELECT
    t.id,
    t.email,
    'PENDING',
    'AWAITING_CORPORATE_ACTION',
    'Waiting for a corporate action to be performed before recording',
    NULL,
    NULL,
    CASE WHEN t.idempotency_key LIKE 'broker-trade:%' THEN 'BROKER_IMPORT' ELSE 'BY_HAND' END,
    COALESCE(t.trade_flow, 'V2'),
    NULL,
    NULL,
    t.idempotency_key,
    t.stock_code,
    t.stock_name,
    t.asset_type,
    t.broker_name,
    t.account_holder_id,
    t.transaction_type,
    COALESCE(t.quantity, 0),
    t.price,
    t.transaction_date,
    t.order_execution_time,
    NULL,
    t.asset_request_json,
    NULL,
    NULL,
    NULL,
    NULL,
    NULL,
    t.created_by,
    t.updated_by,
    t.created_at,
    t.updated_at
FROM portfolio.transactions t
WHERE t.status = 'TEMPORARY'
ON CONFLICT (id) DO NOTHING;

DELETE FROM portfolio.transactions
WHERE status = 'TEMPORARY'
  AND id IN (SELECT id FROM portfolio.pending_trades);
