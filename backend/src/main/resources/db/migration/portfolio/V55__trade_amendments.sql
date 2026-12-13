-- W-540k (K1): correcting a trade — a void fact on the trade and an append-only amendment log (plan W-540k.md).
-- voided_at NULL means live; a voided trade is not replayed, held or sold. trade_amendments is never updated or deleted,
-- except by erasure, like portfolio.holding_corrections.
ALTER TABLE portfolio.transactions ADD COLUMN voided_at TIMESTAMP(6);

CREATE TABLE portfolio.trade_amendments (
    id                    VARCHAR(255) PRIMARY KEY,
    email                 TEXT         NOT NULL,
    transaction_id        VARCHAR(255) NOT NULL,
    kind                  TEXT         NOT NULL,
    before_json           TEXT         NOT NULL,
    after_json            TEXT         NOT NULL,
    reason                TEXT         NOT NULL,
    request_id            VARCHAR(255),
    created_by            TEXT,
    updated_by            TEXT,
    created_at            TIMESTAMP(6),
    updated_at            TIMESTAMP(6)
);
CREATE INDEX trade_amendment_transaction_idx ON portfolio.trade_amendments (transaction_id);
CREATE INDEX trade_amendment_user_idx ON portfolio.trade_amendments (email);
