-- W-440c1 (D-1057 C8a, D-1058): the date a user's broker imports start from, per broker and account holder. Trades before it were
-- entered by hand and cannot be recognised in a broker's file (their identity differs), so an import refuses rows before it.
-- Set once by the user (PUT /api/v1/me/portfolio/broker-import-starts); a different date is refused, a correction being a runbook step.
CREATE TABLE broker_import_starts (
    id             VARCHAR(255) PRIMARY KEY,
    email          TEXT         NOT NULL,
    broker_name    TEXT         NOT NULL,
    account_holder TEXT         NOT NULL,
    starts_on      DATE         NOT NULL,
    created_by     TEXT,
    updated_by     TEXT,
    created_at     TIMESTAMP(6),
    updated_at     TIMESTAMP(6)
);
CREATE UNIQUE INDEX broker_import_start_idx ON broker_import_starts (email, broker_name, account_holder);
