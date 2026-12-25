-- W-540c1 (C4, E10): applied-action ledger replacing the date watermark (lastly_performed_corporate_action).
-- Keyed per (corporate_action_id, email, broker_name, account_holder_id) with NULLS NOT DISTINCT so empty-holdings
-- and legacy backfilled rows (account_holder_id IS NULL) are deduplicated idempotently.
-- corporate.lastly_performed_corporate_action stays read-only until W-540m.
CREATE TABLE corporate.applied_corporate_actions (
    id                  VARCHAR(255) PRIMARY KEY,
    corporate_action_id VARCHAR(255) NOT NULL REFERENCES corporate.corporate_action (id),
    email               TEXT         NOT NULL,
    stock_code          TEXT         NOT NULL,
    broker_name         TEXT         NOT NULL,
    account_holder_id   TEXT,
    applied_at          TIMESTAMP(6) NOT NULL,
    created_by          TEXT,
    updated_by          TEXT,
    created_at          TIMESTAMP(6),
    updated_at          TIMESTAMP(6)
);

CREATE UNIQUE INDEX applied_ca_key_idx
    ON corporate.applied_corporate_actions (corporate_action_id, email, broker_name, account_holder_id) NULLS NOT DISTINCT;
CREATE INDEX applied_ca_email_idx ON corporate.applied_corporate_actions (email);
CREATE INDEX applied_ca_stock_idx ON corporate.applied_corporate_actions (stock_code);

INSERT INTO corporate.applied_corporate_actions (
    id, corporate_action_id, email, stock_code, broker_name, account_holder_id,
    applied_at, created_by, updated_by, created_at, updated_at
)
SELECT
    md5(ca.id || '|' || l.email || '|' || COALESCE(l.broker_name, '')),
    ca.id,
    l.email,
    ca.stock_code,
    l.broker_name,
    NULL,
    COALESCE(l.updated_at, l.created_at, NOW()),
    l.created_by,
    l.updated_by,
    l.created_at,
    l.updated_at
FROM corporate.lastly_performed_corporate_action l
JOIN corporate.corporate_action ca
  ON ca.stock_code = l.stock_code
 AND ca.asset_type = l.asset_type
 AND ca.type = l.action_type
 AND ca.ex_date IS NOT NULL
 AND l.action_date IS NOT NULL
 AND ca.ex_date <= l.action_date
WHERE l.broker_name IS NOT NULL
ON CONFLICT (corporate_action_id, email, broker_name, account_holder_id) DO NOTHING;
