-- W-586e e1: one inclusive coverage period per broker file.
CREATE TABLE portfolio.covered_periods (
    id                VARCHAR(255) PRIMARY KEY,
    email             TEXT         NOT NULL,
    broker_name       TEXT         NOT NULL,
    account_holder_id TEXT         NOT NULL,
    covers_from       DATE         NOT NULL,
    covers_to         DATE         NOT NULL,
    period_source     TEXT         NOT NULL,
    file_name         TEXT         NOT NULL,
    created_by        TEXT,
    updated_by        TEXT,
    created_at        TIMESTAMP(6),
    updated_at        TIMESTAMP(6),
    CONSTRAINT covered_period_dates CHECK (covers_from <= covers_to),
    CONSTRAINT covered_period_source CHECK (period_source IN ('STATED', 'ROWS'))
);
CREATE INDEX covered_period_scope_idx ON portfolio.covered_periods (email, broker_name, account_holder_id);
