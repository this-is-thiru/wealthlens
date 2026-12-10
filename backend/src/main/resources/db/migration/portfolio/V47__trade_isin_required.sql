-- W-524 (D-1298 D1a, D3): every security row (EQUITY, MUTUAL_FUND, BOND, GOLD_BOND) carries its ISIN;
-- non-security rows (FD, INSURANCE, LAND_OR_BUILDING) carry none. Stored rows were filled by runbook §1.39 (m1.27).
ALTER TABLE portfolio.transactions ADD CONSTRAINT transactions_security_isin_check CHECK (
    (asset_type IN ('EQUITY', 'MUTUAL_FUND', 'BOND', 'GOLD_BOND') AND isin IS NOT NULL AND isin <> '')
    OR (asset_type NOT IN ('EQUITY', 'MUTUAL_FUND', 'BOND', 'GOLD_BOND') AND isin IS NULL)
);
ALTER TABLE portfolio.assets ADD CONSTRAINT assets_security_isin_check CHECK (
    (asset_type IN ('EQUITY', 'MUTUAL_FUND', 'BOND', 'GOLD_BOND') AND isin IS NOT NULL AND isin <> '')
    OR (asset_type NOT IN ('EQUITY', 'MUTUAL_FUND', 'BOND', 'GOLD_BOND') AND isin IS NULL)
);
ALTER TABLE portfolio.trade_outcomes ADD CONSTRAINT trade_outcomes_security_isin_check CHECK (
    (asset_type IN ('EQUITY', 'MUTUAL_FUND', 'BOND', 'GOLD_BOND') AND isin IS NOT NULL AND isin <> '')
    OR (asset_type NOT IN ('EQUITY', 'MUTUAL_FUND', 'BOND', 'GOLD_BOND') AND isin IS NULL)
);
