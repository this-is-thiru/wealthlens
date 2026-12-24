-- W-650b (D-1631): one row per stock, fund or bond, by the code its trades are kept under. What a code is was stated by every trade
-- of it; this is the one record. A land or building, a deposit and a policy are no instrument: no ISIN names them (D-1298 D3).
CREATE TABLE portfolio.instruments (
    stock_code   TEXT PRIMARY KEY,
    name         TEXT,
    asset_type   TEXT,
    kind         TEXT,
    category     TEXT,
    confirmed_at TIMESTAMP(6),
    created_by   TEXT,
    updated_by   TEXT,
    created_at   TIMESTAMP(6),
    updated_at   TIMESTAMP(6),
    CONSTRAINT instrument_kind_is_of_its_asset_type CHECK (kind IS NULL
        OR (asset_type = 'EQUITY' AND kind IN ('COMPANY_SHARE', 'EXCHANGE_TRADED_FUND', 'REIT', 'INVIT'))
        OR (asset_type = kind AND kind IN ('MUTUAL_FUND', 'BOND', 'GOLD_BOND'))),
    CONSTRAINT instrument_confirmed_is_known CHECK (confirmed_at IS NULL OR (name IS NOT NULL AND kind IS NOT NULL))
);

-- Every code a trade, lot, sale, movement, transfer or waiting trade is kept under, or an identifier or registered fact names. The type is
-- the one most of its records carry and the name the one its latest record carries. The kind is filled where the records settle it: a fund,
-- a bond and a gold bond are their type, a registered trust its registered kind. A share and an exchange-traded fund both trade as EQUITY,
-- so theirs waits for the owner. Nothing is confirmed here.
WITH records AS (
    SELECT stock_code, stock_name, asset_type, transaction_date AS seen_on FROM portfolio.transactions
    UNION ALL SELECT stock_code, stock_name, asset_type, transaction_date FROM portfolio.assets
    UNION ALL SELECT stock_code, stock_name, asset_type, sell_date FROM portfolio.trade_outcomes
    UNION ALL SELECT stock_code, stock_name, asset_type, movement_date FROM portfolio.security_movements
    UNION ALL SELECT stock_code, stock_name, asset_type, transfer_date FROM portfolio.custody_transfers
), of_instruments AS (
    SELECT * FROM records WHERE stock_code IS NOT NULL AND asset_type IN ('EQUITY', 'MUTUAL_FUND', 'BOND', 'GOLD_BOND')
), known AS (
    SELECT stock_code, mode() WITHIN GROUP (ORDER BY asset_type) AS asset_type,
           (array_agg(stock_name ORDER BY seen_on DESC NULLS LAST, stock_name) FILTER (WHERE stock_name IS NOT NULL))[1] AS name
    FROM of_instruments GROUP BY stock_code
), codes AS (
    SELECT stock_code FROM known
    UNION SELECT stock_code FROM portfolio.instrument_aliases
    UNION SELECT stock_code FROM portfolio.instrument_fund_shares
    UNION SELECT stock_code FROM portfolio.instrument_bond_facts
    UNION SELECT stock_code FROM portfolio.instrument_business_trusts
    UNION SELECT stock_code FROM portfolio.instrument_maturities
    UNION SELECT stock_code FROM portfolio.instrument_valuations
)
INSERT INTO portfolio.instruments (stock_code, name, asset_type, kind, created_by, created_at, updated_by, updated_at)
SELECT codes.stock_code, known.name, known.asset_type,
       CASE WHEN known.asset_type = 'EQUITY' THEN trusts.kind ELSE known.asset_type END,
       'V75', now() AT TIME ZONE 'UTC', 'V75', now() AT TIME ZONE 'UTC'
FROM codes
LEFT JOIN known USING (stock_code)
LEFT JOIN portfolio.instrument_business_trusts trusts USING (stock_code);

-- An identifier names an instrument on file
ALTER TABLE portfolio.instrument_aliases ADD CONSTRAINT instrument_alias_instrument_fk
    FOREIGN KEY (stock_code) REFERENCES portfolio.instruments (stock_code) ON UPDATE CASCADE;
