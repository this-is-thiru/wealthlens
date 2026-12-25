-- W-502a (D-1273): brokercharges' rows name their account holder by id, as V35 did the portfolio's; the holders are V35's.
DROP INDEX brokercharges.user_charge_dedupe_idx;

ALTER TABLE brokercharges.charge_accounts ADD COLUMN account_holder_id VARCHAR(255);
UPDATE brokercharges.charge_accounts t SET account_holder_id = h.id, account_holder = h.name
FROM portfolio.account_holders h
WHERE h.email = t.email
  AND CASE WHEN coalesce(lower(btrim(regexp_replace(t.account_holder, '\s+', ' ', 'g'))), '') IN ('', 'self') THEN h.own
           ELSE NOT h.own AND lower(btrim(regexp_replace(h.name, '\s+', ' ', 'g'))) = lower(btrim(regexp_replace(t.account_holder, '\s+', ' ', 'g'))) END;
ALTER TABLE brokercharges.charge_accounts ALTER COLUMN account_holder_id SET NOT NULL;

ALTER TABLE brokercharges.user_charges ADD COLUMN account_holder_id VARCHAR(255);
UPDATE brokercharges.user_charges t SET account_holder_id = h.id, account_holder = h.name
FROM portfolio.account_holders h
WHERE h.email = t.email
  AND CASE WHEN coalesce(lower(btrim(regexp_replace(t.account_holder, '\s+', ' ', 'g'))), '') IN ('', 'self') THEN h.own
           ELSE NOT h.own AND lower(btrim(regexp_replace(h.name, '\s+', ' ', 'g'))) = lower(btrim(regexp_replace(t.account_holder, '\s+', ' ', 'g'))) END;
ALTER TABLE brokercharges.user_charges ALTER COLUMN account_holder_id SET NOT NULL;

CREATE INDEX user_charge_holder_idx ON brokercharges.user_charges (email, account_holder_id, broker_name, stock_code, transaction_date);
