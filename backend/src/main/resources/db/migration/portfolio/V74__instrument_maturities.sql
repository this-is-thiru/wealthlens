-- W-540q12 (D-1628): the day an instrument matures, one per stock code, as the owner registers it. A lot an issue allotted carries no
-- maturity of its own, and the day belongs to the bond, not to one buy of it.
CREATE TABLE portfolio.instrument_maturities (
    id          VARCHAR(255) PRIMARY KEY,
    stock_code  TEXT NOT NULL,
    matures_on  DATE NOT NULL,
    created_by  TEXT,
    updated_by  TEXT,
    created_at  TIMESTAMP(6),
    updated_at  TIMESTAMP(6),
    UNIQUE (stock_code)
);
