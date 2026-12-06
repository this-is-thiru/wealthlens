-- W-485 (D-1272): the portfolio's account_holder whose trades a profile is taxed on; NULL where it names none.
ALTER TABLE taxplanning.tax_profiles
    ADD COLUMN IF NOT EXISTS account_holder TEXT;
