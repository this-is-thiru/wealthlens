-- W-694 (D-1659): the six schemas of V25 become one for each of the three modules, so a module that is split off takes its schema with
-- it. A change to the catalogue only: rows, indexes and constraints go with each table, nothing is copied, and the script is one
-- transaction. DROP SCHEMA refuses a schema that still holds a table, so one this script does not know stops it whole.
-- The way back is docs/taxplanning-build/tools/undo_v81.sql.

ALTER SCHEMA auth RENAME TO identity;
ALTER TABLE shared.privacy_breach_intimations SET SCHEMA identity;
ALTER TABLE shared.privacy_breach_notice_affected SET SCHEMA identity;
ALTER TABLE shared.privacy_breach_notices SET SCHEMA identity;
ALTER TABLE shared.privacy_consents SET SCHEMA identity;
ALTER TABLE shared.privacy_erasure_requests SET SCHEMA identity;
ALTER TABLE shared.privacy_grievances SET SCHEMA identity;
ALTER TABLE shared.privacy_processing_log SET SCHEMA identity;
DROP SCHEMA shared;

ALTER TABLE brokercharges.charge_account_billing_events SET SCHEMA portfolio;
ALTER TABLE brokercharges.charge_accounts SET SCHEMA portfolio;
ALTER TABLE brokercharges.charge_catalogue SET SCHEMA portfolio;
ALTER TABLE brokercharges.charge_instruments SET SCHEMA portfolio;
ALTER TABLE brokercharges.charge_schedules SET SCHEMA portfolio;
ALTER TABLE brokercharges.user_charge_amounts SET SCHEMA portfolio;
ALTER TABLE brokercharges.user_charge_lines SET SCHEMA portfolio;
ALTER TABLE brokercharges.user_charges SET SCHEMA portfolio;
DROP SCHEMA brokercharges;

ALTER TABLE corporate.applied_corporate_actions SET SCHEMA portfolio;
ALTER TABLE corporate.corporate_action SET SCHEMA portfolio;
ALTER TABLE corporate.corporate_action_demerger_stocks SET SCHEMA portfolio;
ALTER TABLE corporate.corporate_action_legs SET SCHEMA portfolio;
ALTER TABLE corporate.lastly_performed_corporate_action SET SCHEMA portfolio;
ALTER TABLE corporate.staged_corporate_actions SET SCHEMA portfolio;
DROP SCHEMA corporate;

ALTER SCHEMA taxplanning RENAME TO tax;
