-- W-437c (D-1088): each bond or debenture's facts, as the owner registers them — whether it is listed in a recognised stock exchange in
-- India and whether it is a market-linked debenture. The tax side's rule data applies the law to them (1961 s.2(42A), s.50AA; 2025
-- s.2(101), s.76); nothing here is a term. One row per stock code; written only by POST /api/v1/admin/portfolio/instrument-bond-facts
-- (SUPER_USER), never seeded.
CREATE TABLE instrument_bond_facts (
    id            VARCHAR(255) PRIMARY KEY,
    stock_code    TEXT         NOT NULL,
    listed        BOOLEAN      NOT NULL,
    market_linked BOOLEAN      NOT NULL,
    created_by    TEXT,
    updated_by    TEXT,
    created_at    TIMESTAMP(6),
    updated_at    TIMESTAMP(6)
);
CREATE UNIQUE INDEX instrument_bond_facts_stock_idx ON instrument_bond_facts (stock_code);
