-- W-540e2b1 (W-540e2b D1): the parent lot a demerger credit came from, so a credit keeps its identity when a later
-- action changes its quantity (W-540e2 D2). Nullable: a trade and a bonus credit have no parent lot. DDL only, no
-- default and no backfill (D4) — a link is adopted when its action is next performed or corrected.
ALTER TABLE portfolio.transactions ADD COLUMN source_lot_id VARCHAR(255);
