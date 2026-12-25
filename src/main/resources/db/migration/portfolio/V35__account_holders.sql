-- W-502a (D-1273): the account holders a login trades for, named by id. Until now each trade carried its holder as typed text,
-- so "Self" and "self" were two holders and a typo started a holding of its own. One row per holder per login; the login's own
-- account is the row marked own. Two holders of a login never share a name ignoring case and spacing.
CREATE TABLE portfolio.account_holders (
    id         VARCHAR(255) PRIMARY KEY,
    email      TEXT         NOT NULL,
    name       TEXT         NOT NULL,
    own        BOOLEAN      NOT NULL,
    created_by TEXT,
    updated_by TEXT,
    created_at TIMESTAMP(6),
    updated_at TIMESTAMP(6)
);
CREATE UNIQUE INDEX account_holder_name_idx ON portfolio.account_holders (email, lower(btrim(regexp_replace(name, '\s+', ' ', 'g'))));
CREATE UNIQUE INDEX account_holder_own_idx ON portfolio.account_holders (email) WHERE own;

-- Every holder already written, in the five portfolio tables and brokercharges' two (W-502a's V36 fills theirs).
CREATE TEMPORARY TABLE w502_written ON COMMIT DROP AS
SELECT email, account_holder FROM portfolio.assets
UNION ALL SELECT email, account_holder FROM portfolio.transactions
UNION ALL SELECT email, account_holder FROM portfolio.trade_outcomes
UNION ALL SELECT email, account_holder FROM portfolio.held_trades
UNION ALL SELECT email, account_holder FROM portfolio.broker_import_starts
UNION ALL SELECT email, account_holder FROM brokercharges.charge_accounts
UNION ALL SELECT email, account_holder FROM brokercharges.user_charges;

-- Each login's own holder; "self" in any case and spacing, a blank and no holder at all are it.
INSERT INTO portfolio.account_holders (id, email, name, own, created_by, updated_by, created_at, updated_at)
SELECT gen_random_uuid()::text, email, 'Self', true, email, email, now() AT TIME ZONE 'UTC', now() AT TIME ZONE 'UTC'
FROM (SELECT DISTINCT email FROM w502_written) logins;

-- Every other name, once per login ignoring case and spacing, spelt as it was most often written.
INSERT INTO portfolio.account_holders (id, email, name, own, created_by, updated_by, created_at, updated_at)
SELECT gen_random_uuid()::text, email, name, false, email, email, now() AT TIME ZONE 'UTC', now() AT TIME ZONE 'UTC'
FROM (SELECT DISTINCT ON (email, folded) email, folded, name
      FROM (SELECT email, btrim(account_holder) AS name, lower(btrim(regexp_replace(account_holder, '\s+', ' ', 'g'))) AS folded, count(*) AS uses
            FROM w502_written WHERE lower(btrim(regexp_replace(account_holder, '\s+', ' ', 'g'))) NOT IN ('', 'self') GROUP BY email, btrim(account_holder), folded) spellings
      ORDER BY email, folded, uses DESC, name) chosen;

-- Two keys name the holder as text; two spellings of one holder would collide on them once made one, so they go first and keys
-- on the id replace them below.
DROP INDEX portfolio.broker_import_start_idx;
DROP INDEX portfolio.held_trade_stock_idx;

ALTER TABLE portfolio.assets ADD COLUMN account_holder_id VARCHAR(255);
UPDATE portfolio.assets t SET account_holder_id = h.id, account_holder = h.name
FROM portfolio.account_holders h
WHERE h.email = t.email
  AND CASE WHEN coalesce(lower(btrim(regexp_replace(t.account_holder, '\s+', ' ', 'g'))), '') IN ('', 'self') THEN h.own
           ELSE NOT h.own AND lower(btrim(regexp_replace(h.name, '\s+', ' ', 'g'))) = lower(btrim(regexp_replace(t.account_holder, '\s+', ' ', 'g'))) END;
ALTER TABLE portfolio.assets ALTER COLUMN account_holder_id SET NOT NULL;

ALTER TABLE portfolio.transactions ADD COLUMN account_holder_id VARCHAR(255);
UPDATE portfolio.transactions t SET account_holder_id = h.id, account_holder = h.name
FROM portfolio.account_holders h
WHERE h.email = t.email
  AND CASE WHEN coalesce(lower(btrim(regexp_replace(t.account_holder, '\s+', ' ', 'g'))), '') IN ('', 'self') THEN h.own
           ELSE NOT h.own AND lower(btrim(regexp_replace(h.name, '\s+', ' ', 'g'))) = lower(btrim(regexp_replace(t.account_holder, '\s+', ' ', 'g'))) END;
ALTER TABLE portfolio.transactions ALTER COLUMN account_holder_id SET NOT NULL;

ALTER TABLE portfolio.trade_outcomes ADD COLUMN account_holder_id VARCHAR(255);
UPDATE portfolio.trade_outcomes t SET account_holder_id = h.id, account_holder = h.name
FROM portfolio.account_holders h
WHERE h.email = t.email
  AND CASE WHEN coalesce(lower(btrim(regexp_replace(t.account_holder, '\s+', ' ', 'g'))), '') IN ('', 'self') THEN h.own
           ELSE NOT h.own AND lower(btrim(regexp_replace(h.name, '\s+', ' ', 'g'))) = lower(btrim(regexp_replace(t.account_holder, '\s+', ' ', 'g'))) END;
ALTER TABLE portfolio.trade_outcomes ALTER COLUMN account_holder_id SET NOT NULL;

ALTER TABLE portfolio.held_trades ADD COLUMN account_holder_id VARCHAR(255);
UPDATE portfolio.held_trades t SET account_holder_id = h.id, account_holder = h.name
FROM portfolio.account_holders h
WHERE h.email = t.email
  AND CASE WHEN coalesce(lower(btrim(regexp_replace(t.account_holder, '\s+', ' ', 'g'))), '') IN ('', 'self') THEN h.own
           ELSE NOT h.own AND lower(btrim(regexp_replace(h.name, '\s+', ' ', 'g'))) = lower(btrim(regexp_replace(t.account_holder, '\s+', ' ', 'g'))) END;
ALTER TABLE portfolio.held_trades ALTER COLUMN account_holder_id SET NOT NULL;

ALTER TABLE portfolio.broker_import_starts ADD COLUMN account_holder_id VARCHAR(255);
UPDATE portfolio.broker_import_starts t SET account_holder_id = h.id, account_holder = h.name
FROM portfolio.account_holders h
WHERE h.email = t.email
  AND CASE WHEN coalesce(lower(btrim(regexp_replace(t.account_holder, '\s+', ' ', 'g'))), '') IN ('', 'self') THEN h.own
           ELSE NOT h.own AND lower(btrim(regexp_replace(h.name, '\s+', ' ', 'g'))) = lower(btrim(regexp_replace(t.account_holder, '\s+', ' ', 'g'))) END;
ALTER TABLE portfolio.broker_import_starts ALTER COLUMN account_holder_id SET NOT NULL;

CREATE UNIQUE INDEX broker_import_start_holder_idx ON portfolio.broker_import_starts (email, broker_name, account_holder_id);
CREATE INDEX held_trade_holder_idx ON portfolio.held_trades (email, stock_code, broker_name, account_holder_id, status);
