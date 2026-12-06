-- W-505a (D-1276): a login's profit and loss is kept per account holder and year, folded by the holder a trade names rather than
-- by its account type. A row with no holder is one written before, holding the SELF and OUTSOURCED buckets; the by-holder rebuild
-- (runbook §1.31) replaces it, and W-507 makes the column NOT NULL once that has run on every database.
ALTER TABLE portfolio.profit_and_loss ADD COLUMN account_holder_id TEXT;
DROP INDEX portfolio.pnl_user_year_idx;
CREATE UNIQUE INDEX pnl_user_year_idx ON portfolio.profit_and_loss (email, account_holder_id, financial_year) NULLS NOT DISTINCT;
