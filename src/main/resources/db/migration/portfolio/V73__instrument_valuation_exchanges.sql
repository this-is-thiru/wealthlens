-- W-590: exchange-specific and walk-back dated instrument valuations; a hand-entered row leaves exchange null.
ALTER TABLE portfolio.instrument_valuations
    ADD COLUMN exchange TEXT,
    ADD COLUMN quoted_on DATE,
    DROP CONSTRAINT instrument_valuations_stock_code_valued_on_key,
    ADD CONSTRAINT instrument_valuations_stock_code_valued_on_exchange_key
        UNIQUE NULLS NOT DISTINCT (stock_code, valued_on, exchange),
    ADD CONSTRAINT instrument_valuations_quoted_on_check
        CHECK (quoted_on IS NULL OR quoted_on <= valued_on);
