-- W-650f (D-1631): what a bond is and when it matures, and which trust a unit is of, are facts of the instrument, so they are its columns.
-- V75 took each registered trust's kind; one registered since is taken here.
ALTER TABLE portfolio.instruments
    ADD COLUMN listed        BOOLEAN,
    ADD COLUMN market_linked BOOLEAN,
    ADD COLUMN matures_on    DATE,
    ADD CONSTRAINT instrument_bond_facts_are_a_bonds CHECK ((listed IS NULL) = (market_linked IS NULL)
        AND (listed IS NULL OR asset_type IS NULL OR asset_type = 'BOND')),
    ADD CONSTRAINT instrument_maturity_is_a_bonds CHECK (matures_on IS NULL OR asset_type IS NULL OR asset_type IN ('BOND', 'GOLD_BOND'));

INSERT INTO portfolio.instruments (stock_code, created_by, created_at, updated_by, updated_at)
SELECT stock_code, 'V78', now() AT TIME ZONE 'UTC', 'V78', now() AT TIME ZONE 'UTC'
FROM (SELECT stock_code FROM portfolio.instrument_bond_facts UNION SELECT stock_code FROM portfolio.instrument_maturities
      UNION SELECT stock_code FROM portfolio.instrument_business_trusts) named
ON CONFLICT (stock_code) DO NOTHING;

UPDATE portfolio.instruments i SET listed = f.listed, market_linked = f.market_linked
FROM portfolio.instrument_bond_facts f WHERE f.stock_code = i.stock_code;
UPDATE portfolio.instruments i SET matures_on = m.matures_on
FROM portfolio.instrument_maturities m WHERE m.stock_code = i.stock_code;
UPDATE portfolio.instruments i SET kind = t.kind, asset_type = 'EQUITY'
FROM portfolio.instrument_business_trusts t WHERE t.stock_code = i.stock_code AND i.kind IS NULL;

DROP TABLE portfolio.instrument_bond_facts;
DROP TABLE portfolio.instrument_maturities;
DROP TABLE portfolio.instrument_business_trusts;
