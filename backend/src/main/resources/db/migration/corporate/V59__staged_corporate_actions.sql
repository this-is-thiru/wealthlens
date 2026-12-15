-- W-540q1: exchange corporate-action rows waiting for review before promotion into corporate.corporate_action.
CREATE TABLE corporate.staged_corporate_actions (
    id                    VARCHAR(255) PRIMARY KEY,
    source_exchange       TEXT         NOT NULL,
    stock_code            TEXT         NOT NULL,
    isin                  VARCHAR(12),
    company_name          TEXT,
    raw_purpose           TEXT         NOT NULL,
    ex_date               DATE,
    record_date           DATE,
    proposed_type         TEXT,
    proposed_payload_json TEXT,
    status                TEXT         NOT NULL,
    promoted_action_id    VARCHAR(255),
    review_note           TEXT,
    created_by            TEXT,
    updated_by            TEXT,
    created_at            TIMESTAMP(6),
    updated_at            TIMESTAMP(6)
);

CREATE UNIQUE INDEX staged_corporate_actions_source_key_idx
    ON corporate.staged_corporate_actions (source_exchange, stock_code, ex_date, raw_purpose) NULLS NOT DISTINCT;
