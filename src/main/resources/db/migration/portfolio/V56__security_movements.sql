-- W-540h1: a holding's entries that are not trades — an IPO or ESOP credit, with its depository reason code, its credit date
-- (R-1) and the cost stated on the credit. Replayed by HoldingRebuild beside the trades, oldest first.
-- Additive: a new table and its indexes, no backfill.
CREATE TABLE portfolio.security_movements (
    id                    VARCHAR(255) PRIMARY KEY,
    email                 TEXT         NOT NULL,
    account_holder_id     VARCHAR(255) NOT NULL,
    broker_name           TEXT,
    asset_type            TEXT,
    stock_code            TEXT,
    stock_name            TEXT,
    isin                  TEXT,
    direction             TEXT         NOT NULL,
    reason_code           TEXT         NOT NULL,
    quantity              DOUBLE PRECISION NOT NULL,
    movement_date         DATE         NOT NULL,
    unit_cost             DOUBLE PRECISION,
    total_cost            DOUBLE PRECISION,
    charges               DOUBLE PRECISION NOT NULL DEFAULT 0,
    notes                 TEXT,
    voided                BOOLEAN      NOT NULL DEFAULT FALSE,
    created_by            TEXT,
    updated_by            TEXT,
    created_at            TIMESTAMP(6),
    updated_at            TIMESTAMP(6)
);
CREATE INDEX security_movement_user_idx ON portfolio.security_movements (email);
CREATE INDEX security_movement_user_stock_idx ON portfolio.security_movements (email, stock_code);
