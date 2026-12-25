-- W-540c2: corporate action announcement/window facts and typed legs table with idempotent backfill.

ALTER TABLE corporate.corporate_action
    ADD COLUMN announcement_date DATE,
    ADD COLUMN window_opens      DATE,
    ADD COLUMN window_closes     DATE,
    ADD COLUMN window_settles    DATE;

CREATE TABLE corporate.corporate_action_legs (
    id                  VARCHAR(255) PRIMARY KEY,
    corporate_action_id VARCHAR(255) NOT NULL REFERENCES corporate.corporate_action (id) ON DELETE CASCADE,
    leg_index           INT          NOT NULL,
    kind                TEXT         NOT NULL,
    target_stock_code   TEXT,
    target_stock_name   TEXT,
    target_isin         VARCHAR(12),
    ratio               TEXT,
    cost_share_percent  NUMERIC(7, 4),
    credited_on         DATE,
    cash_per_unit       NUMERIC(19, 4),
    face_value_to       NUMERIC(19, 4),
    call_amount         NUMERIC(19, 4),
    call_due_date       DATE,
    lapse_date          DATE,
    created_by          TEXT,
    updated_by          TEXT,
    created_at          TIMESTAMP(6),
    updated_at          TIMESTAMP(6)
);

CREATE UNIQUE INDEX corporate_action_legs_ca_idx_uq
    ON corporate.corporate_action_legs (corporate_action_id, leg_index);

CREATE INDEX corporate_action_legs_target_code_idx
    ON corporate.corporate_action_legs (target_stock_code);

-- BACKFILL_START
INSERT INTO corporate.corporate_action_legs (
    id, corporate_action_id, leg_index, kind, target_stock_code, target_stock_name,
    target_isin, ratio, cost_share_percent, created_by, created_at
)
SELECT gen_random_uuid()::text, ca.id, 0, 'TO_INSTRUMENT', ca.stock_code, ca.stock_name,
       ca.to_isin, ca.ratio, 100.0000, 'flyway-v50', NOW()
  FROM corporate.corporate_action ca
 WHERE ca.type = 'STOCK_SPLIT'
ON CONFLICT (corporate_action_id, leg_index) DO NOTHING;

INSERT INTO corporate.corporate_action_legs (
    id, corporate_action_id, leg_index, kind, target_stock_code, target_stock_name,
    ratio, credited_on, created_by, created_at
)
SELECT gen_random_uuid()::text, ca.id, 0, 'TO_INSTRUMENT', ca.stock_code, ca.stock_name,
       ca.ratio, ca.allotment_date, 'flyway-v50', NOW()
  FROM corporate.corporate_action ca
 WHERE ca.type = 'BONUS'
ON CONFLICT (corporate_action_id, leg_index) DO NOTHING;

INSERT INTO corporate.corporate_action_legs (
    id, corporate_action_id, leg_index, kind, target_stock_code, target_stock_name,
    target_isin, ratio, cost_share_percent, created_by, created_at
)
SELECT gen_random_uuid()::text, ca.id, 0, 'TO_INSTRUMENT', ca.to_stock_code, ca.to_stock_name,
       ca.to_isin, '1:1', 100.0000, 'flyway-v50', NOW()
  FROM corporate.corporate_action ca
 WHERE ca.type = 'NAME_OR_SYMBOL_CHANGE'
ON CONFLICT (corporate_action_id, leg_index) DO NOTHING;

INSERT INTO corporate.corporate_action_legs (
    id, corporate_action_id, leg_index, kind, target_stock_code, target_stock_name,
    target_isin, ratio, cost_share_percent, created_by, created_at
)
SELECT gen_random_uuid()::text, ca.id, 0, 'TO_INSTRUMENT', ca.stock_code, ca.stock_name,
       ca.to_isin, '1:1', 100.0000, 'flyway-v50', NOW()
  FROM corporate.corporate_action ca
 WHERE ca.type = 'ISIN_CHANGE'
ON CONFLICT (corporate_action_id, leg_index) DO NOTHING;

INSERT INTO corporate.corporate_action_legs (
    id, corporate_action_id, leg_index, kind, target_stock_code, target_stock_name,
    target_isin, cost_share_percent, created_by, created_at
)
SELECT gen_random_uuid()::text, ca.id, 0, 'TO_INSTRUMENT',
       COALESCE(NULLIF(ca.main_stock_code, ''), ca.stock_code),
       COALESCE(NULLIF(ca.main_stock_name, ''), ca.stock_name),
       ca.to_isin,
       CASE WHEN ca.demerger_price_ratio ~ '^[0-9]+(\.[0-9]+)?:' THEN split_part(ca.demerger_price_ratio, ':', 1)::numeric(7, 4) END,
       'flyway-v50', NOW()
  FROM corporate.corporate_action ca
 WHERE ca.type = 'DEMERGER'
ON CONFLICT (corporate_action_id, leg_index) DO NOTHING;

INSERT INTO corporate.corporate_action_legs (
    id, corporate_action_id, leg_index, kind, target_stock_code, target_stock_name,
    target_isin, ratio, cost_share_percent, credited_on, created_by, created_at
)
SELECT gen_random_uuid()::text, ca.id, ds.rn::int, 'TO_INSTRUMENT',
       ds.stock_code, ds.stock_name, ds.isin, ca.demerger_ratio,
       CASE WHEN ca.demerger_price_ratio ~ '^[0-9]+(\.[0-9]+)?(:[0-9]+(\.[0-9]+)?)+$'
            THEN NULLIF(split_part(ca.demerger_price_ratio, ':', (ds.rn + 1)::int), '')::numeric(7, 4) END,
       ca.allotment_date, 'flyway-v50', NOW()
  FROM corporate.corporate_action ca
  JOIN (
      SELECT corporate_action_id, stock_code, stock_name, isin,
             ROW_NUMBER() OVER (PARTITION BY corporate_action_id ORDER BY stock_code) AS rn
        FROM corporate.corporate_action_demerger_stocks
  ) ds ON ds.corporate_action_id = ca.id
 WHERE ca.type = 'DEMERGER'
ON CONFLICT (corporate_action_id, leg_index) DO NOTHING;
