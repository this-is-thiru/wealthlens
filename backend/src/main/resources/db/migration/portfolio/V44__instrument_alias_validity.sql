-- W-521 (D-1298, C1a): the days an ISIN was its code's, both inclusive, either open. A code holds at most one ISIN on any day;
-- InstrumentAliasService refuses an overlap (D-1298: the service, not an exclusion constraint). A broker's own value has no days.
-- Aliases on file before stay open at both ends; runbook §1.38 lists the codes holding more than one.
ALTER TABLE portfolio.instrument_aliases ADD COLUMN valid_from DATE, ADD COLUMN valid_to DATE;
ALTER TABLE portfolio.instrument_aliases ADD CONSTRAINT instrument_alias_days_isin_only
    CHECK (kind = 'ISIN' OR (valid_from IS NULL AND valid_to IS NULL));
ALTER TABLE portfolio.instrument_aliases ADD CONSTRAINT instrument_alias_days_in_order
    CHECK (valid_from IS NULL OR valid_to IS NULL OR valid_from <= valid_to);
