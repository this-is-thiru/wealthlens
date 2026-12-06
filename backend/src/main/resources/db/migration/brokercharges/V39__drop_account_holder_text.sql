-- W-502b: brokercharges' rows drop their copy of the account holder's name, as V38 did the portfolio's; the name is read from
-- portfolio.account_holders by the row's account_holder_id (V36). No index names the column (V36 dropped user_charge_dedupe_idx).
ALTER TABLE brokercharges.charge_accounts DROP COLUMN account_holder;
ALTER TABLE brokercharges.user_charges DROP COLUMN account_holder;
