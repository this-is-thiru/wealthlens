-- W-600 (D-1501): business-trust units (REIT / InvIT) registered by stock code.
CREATE TABLE portfolio.instrument_business_trusts (
    id          VARCHAR(255) PRIMARY KEY,
    stock_code  TEXT NOT NULL,
    kind        TEXT NOT NULL,
    created_by  TEXT,
    updated_by  TEXT,
    created_at  TIMESTAMP(6),
    updated_at  TIMESTAMP(6),
    UNIQUE (stock_code),
    CHECK (kind IN ('REIT', 'INVIT'))
);
