-- W-540j (J1): a trade's nature and the broker's own product text (batch plan W-540j.md). trade_nature is DELIVERY or INTRADAY;
-- NULL means the row was stored before W-540j and is read as delivery. product is the broker's own product text as given
-- (W-540g G3). Both are additive, with nothing to backfill.
ALTER TABLE portfolio.transactions ADD COLUMN trade_nature VARCHAR(255);
ALTER TABLE portfolio.transactions ADD COLUMN product TEXT;
ALTER TABLE portfolio.pending_trades ADD COLUMN trade_nature VARCHAR(255);
ALTER TABLE portfolio.pending_trades ADD COLUMN product TEXT;
