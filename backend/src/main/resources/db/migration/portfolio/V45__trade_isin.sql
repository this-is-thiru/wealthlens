-- W-522 (D-1298 D1a): a security's transaction stores the ISIN as traded, its lot as acquired, its sale outcome as sold. Nullable
-- until the stored rows are filled (runbook §1.39) and W-524 requires it; FD and INSURANCE rows carry none.
ALTER TABLE portfolio.transactions ADD COLUMN isin VARCHAR(12);
ALTER TABLE portfolio.assets ADD COLUMN isin VARCHAR(12);
ALTER TABLE portfolio.trade_outcomes ADD COLUMN isin VARCHAR(12);
