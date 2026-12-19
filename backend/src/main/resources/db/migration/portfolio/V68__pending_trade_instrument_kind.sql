-- W-596 (D-1433 C2): unresolved broker trade rows keep the instrument value as written in stock_code
-- and record its InstrumentAliasKind here until an alias is registered and the row releases.
ALTER TABLE portfolio.pending_trades
    ADD COLUMN IF NOT EXISTS instrument_kind TEXT;
