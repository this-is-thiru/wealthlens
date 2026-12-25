-- W-502b: each row names its account holder by id since W-502a (V35); the copy of the holder's name beside it goes, so the
-- register (portfolio.account_holders) is the one place a name is kept and a rename changes one row. No index names the column
-- (V35 dropped broker_import_start_idx and held_trade_stock_idx).
ALTER TABLE portfolio.assets DROP COLUMN account_holder;
ALTER TABLE portfolio.transactions DROP COLUMN account_holder;
ALTER TABLE portfolio.trade_outcomes DROP COLUMN account_holder;
ALTER TABLE portfolio.held_trades DROP COLUMN account_holder;
ALTER TABLE portfolio.broker_import_starts DROP COLUMN account_holder;
