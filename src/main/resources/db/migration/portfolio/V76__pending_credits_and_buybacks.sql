-- W-650d (D-1631): a file's IPO credits and buybacks of a stock not on file are held as its trades are, instead of refusing the file.
-- What the row is must survive until the stock is known: a credit is recorded as a movement, and a buyback never as a market sale.
ALTER TABLE portfolio.pending_trades
    ADD COLUMN movement_reason TEXT,
    ADD COLUMN settlement      TEXT;
