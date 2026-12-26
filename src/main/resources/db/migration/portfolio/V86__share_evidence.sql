-- Evidence belongs to a recorded entry. A replay may replace its lots and outcomes.
ALTER TABLE portfolio.transactions ADD COLUMN share_evidence_json text;
ALTER TABLE portfolio.security_movements ADD COLUMN share_evidence_json text;
ALTER TABLE portfolio.trade_outcomes ADD COLUMN source_buy_entry_id text;
