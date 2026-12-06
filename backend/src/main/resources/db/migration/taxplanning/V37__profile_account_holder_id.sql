-- W-502a (D-1273): a profile names the account holder whose trades are its own by the holder's id, not by W-485's typed name
-- (V34, never on a shared database). The profile holding the portfolio names the login's own holder, made here for a login
-- that has a profile but has not traded, as the app makes it on first use.
ALTER TABLE taxplanning.tax_profiles DROP COLUMN account_holder;
ALTER TABLE taxplanning.tax_profiles ADD COLUMN account_holder_id VARCHAR(255);
INSERT INTO portfolio.account_holders (id, email, name, own, created_by, updated_by, created_at, updated_at)
SELECT gen_random_uuid()::text, email, 'Self', true, email, email, now() AT TIME ZONE 'UTC', now() AT TIME ZONE 'UTC'
FROM (SELECT DISTINCT email FROM taxplanning.tax_profiles WHERE holds_portfolio) holders
ON CONFLICT (email) WHERE own DO NOTHING;
UPDATE taxplanning.tax_profiles p SET account_holder_id = h.id
FROM portfolio.account_holders h
WHERE p.holds_portfolio AND h.email = p.email AND h.own;
