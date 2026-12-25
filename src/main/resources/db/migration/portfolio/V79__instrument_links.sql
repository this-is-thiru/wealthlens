-- W-650g (D-1631): a record of a stock names an instrument on file, and is of its type: one that is neither is refused by the database.
-- A deposit or policy traded by hand goes on file under its own type; V75 took the four kinds an ISIN names.
INSERT INTO portfolio.instruments (stock_code, name, asset_type, created_by, created_at, updated_by, updated_at)
SELECT stock_code, max(stock_name), min(asset_type), 'V79', now() AT TIME ZONE 'UTC', 'V79', now() AT TIME ZONE 'UTC'
FROM (SELECT stock_code, stock_name, asset_type FROM portfolio.transactions
      UNION ALL SELECT stock_code, stock_name, asset_type FROM portfolio.assets) records
WHERE stock_code IS NOT NULL AND asset_type IN ('FD', 'INSURANCE')
GROUP BY stock_code
ON CONFLICT (stock_code) DO NOTHING;

ALTER TABLE portfolio.instruments ADD CONSTRAINT instrument_code_and_type_key UNIQUE (stock_code, asset_type);

ALTER TABLE portfolio.transactions ADD CONSTRAINT transaction_instrument_fk
    FOREIGN KEY (stock_code, asset_type) REFERENCES portfolio.instruments (stock_code, asset_type);
ALTER TABLE portfolio.assets ADD CONSTRAINT asset_instrument_fk
    FOREIGN KEY (stock_code, asset_type) REFERENCES portfolio.instruments (stock_code, asset_type);
ALTER TABLE portfolio.security_movements ADD CONSTRAINT security_movement_instrument_fk
    FOREIGN KEY (stock_code, asset_type) REFERENCES portfolio.instruments (stock_code, asset_type);
ALTER TABLE portfolio.custody_transfers ADD CONSTRAINT custody_transfer_instrument_fk
    FOREIGN KEY (stock_code, asset_type) REFERENCES portfolio.instruments (stock_code, asset_type);

-- A property's sale is kept beside the others under the property's own name, which is no instrument
ALTER TABLE portfolio.trade_outcomes
    ADD COLUMN instrument_code TEXT GENERATED ALWAYS AS (CASE WHEN asset_type <> 'LAND_OR_BUILDING' THEN stock_code END) STORED,
    ADD CONSTRAINT trade_outcome_instrument_fk
        FOREIGN KEY (instrument_code, asset_type) REFERENCES portfolio.instruments (stock_code, asset_type);

ALTER TABLE portfolio.instrument_fund_shares ADD CONSTRAINT instrument_fund_shares_instrument_fk
    FOREIGN KEY (stock_code) REFERENCES portfolio.instruments (stock_code);
ALTER TABLE portfolio.instrument_valuations ADD CONSTRAINT instrument_valuation_instrument_fk
    FOREIGN KEY (stock_code) REFERENCES portfolio.instruments (stock_code);

-- Checked on every change of an instrument, so looked up by index; the other tables have one that starts with the code
CREATE INDEX transaction_instrument_idx ON portfolio.transactions (stock_code, asset_type);
CREATE INDEX asset_instrument_idx ON portfolio.assets (stock_code, asset_type);
CREATE INDEX trade_outcome_instrument_idx ON portfolio.trade_outcomes (instrument_code, asset_type);
CREATE INDEX security_movement_instrument_idx ON portfolio.security_movements (stock_code, asset_type);
CREATE INDEX custody_transfer_instrument_idx ON portfolio.custody_transfers (stock_code, asset_type);
