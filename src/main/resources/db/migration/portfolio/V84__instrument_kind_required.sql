-- W-782, W-784 (D-1750): every stock, fund and bond says what it is; only a deposit or a policy has no kind. A row without one stops this
-- migration, since nothing on file tells a share from an exchange-traded fund: runbook §1.95 lists them first.
ALTER TABLE portfolio.instruments
    ADD COLUMN fund_underlying TEXT,
    ALTER COLUMN asset_type SET NOT NULL,
    ADD CONSTRAINT instrument_has_a_kind CHECK (kind IS NOT NULL OR asset_type IN ('FD', 'INSURANCE')),
    ADD CONSTRAINT instrument_underlying_is_a_funds CHECK (fund_underlying IS NULL
        OR (kind IS NOT NULL AND kind IN ('EXCHANGE_TRADED_FUND', 'MUTUAL_FUND')));
