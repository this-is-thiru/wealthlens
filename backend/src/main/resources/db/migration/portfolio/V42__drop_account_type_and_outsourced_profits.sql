-- W-507 (D-1281): runbook §1.31's move and rebuild ran on every database, and they were the last readers of these columns.
-- One transaction: a profit-and-loss row naming no holder stops the start and changes nothing (runbook §1.33).
ALTER TABLE portfolio.assets DROP COLUMN account_type;
ALTER TABLE portfolio.transactions DROP COLUMN account_type;
ALTER TABLE portfolio.trade_outcomes DROP COLUMN account_type;
ALTER TABLE portfolio.profit_and_loss DROP COLUMN out_sourced_realised_profits_json;
ALTER TABLE portfolio.profit_and_loss ALTER COLUMN account_holder_id SET NOT NULL;
