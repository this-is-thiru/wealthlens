-- W-505b (C1a): a profile is taxed on every trade of the holder it names (account_holder_id); "holds the portfolio" decided
-- nothing more since V37 named the own holder on every profile that held it. Runbook §1.32 checks no such profile is left unnamed.
ALTER TABLE taxplanning.tax_profiles DROP COLUMN holds_portfolio;
