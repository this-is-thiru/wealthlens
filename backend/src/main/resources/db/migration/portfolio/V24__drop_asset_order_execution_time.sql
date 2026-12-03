-- W-214 (D-1178): a lot's own execution time was never written — each execution's time lives in order_time_quantities_json, and
-- the transaction keeps its own. Runbook §1.15 reads 0 lots with a value on every database before the release that carries this script.

ALTER TABLE assets DROP COLUMN IF EXISTS order_execution_time;
