-- W-437a (D-1072, D-1073): a fund's holdings shares per tax year, as its factsheet states them, in basis points (1/100 of a per
-- cent). The tax side's rule data applies the law's thresholds to them (1961 s.112A Explanation (a), s.50AA Explanation (ii); 2025
-- s.198(8), s.76(5)(b)); nothing here is a class. One row per fund and tax year; written only by
-- POST /api/v1/admin/portfolio/instrument-fund-shares (SUPER_USER), never seeded.
CREATE TABLE instrument_fund_shares (
    id                                     VARCHAR(255) PRIMARY KEY,
    stock_code                             TEXT         NOT NULL,
    tax_year                               TEXT         NOT NULL,
    listed_equity_basis_points             INTEGER      NOT NULL,
    debt_and_money_market_basis_points     INTEGER      NOT NULL,
    exchange_traded_fund_units_basis_points INTEGER     NOT NULL,
    exchange_traded_fund_equity_basis_points INTEGER    NOT NULL,
    debt_fund_units_basis_points           INTEGER      NOT NULL,
    created_by                             TEXT,
    updated_by                             TEXT,
    created_at                             TIMESTAMP(6),
    updated_at                             TIMESTAMP(6)
);
CREATE UNIQUE INDEX instrument_fund_shares_year_idx ON instrument_fund_shares (stock_code, tax_year);

-- W-437a: the sub-class this column was kept for is replaced by the fund's shares above; nothing ever wrote it (runbook §1.5's
-- precheck counts the rows holding a value, expected 0).
ALTER TABLE trade_outcomes DROP COLUMN instrument_sub_class;
