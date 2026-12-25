-- W-373 (D-1173): the insurance module is removed; nothing wrote or read these tables. Runbook §1.14 reads 0 rows in both on
-- every database before the release that carries this script. The child table goes first: it references insurances (V1).

DROP TABLE IF EXISTS insurance_policy_details;
DROP TABLE IF EXISTS insurances;
