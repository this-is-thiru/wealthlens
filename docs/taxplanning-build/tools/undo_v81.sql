-- The way back from V81 (W-694, D-1659), for starting a version of the app from before it: every table returns to the schema it had.
-- Stop the app first and run it in one transaction: psql --single-transaction -v ON_ERROR_STOP=1 -f undo_v81.sql
-- The history row goes too, so that a later version applies V81 again. Tested by SchemaPerModuleIntegrationTest.

ALTER SCHEMA tax RENAME TO taxplanning;

CREATE SCHEMA corporate;
ALTER TABLE portfolio.applied_corporate_actions SET SCHEMA corporate;
ALTER TABLE portfolio.corporate_action SET SCHEMA corporate;
ALTER TABLE portfolio.corporate_action_demerger_stocks SET SCHEMA corporate;
ALTER TABLE portfolio.corporate_action_legs SET SCHEMA corporate;
ALTER TABLE portfolio.lastly_performed_corporate_action SET SCHEMA corporate;
ALTER TABLE portfolio.staged_corporate_actions SET SCHEMA corporate;

CREATE SCHEMA brokercharges;
ALTER TABLE portfolio.charge_account_billing_events SET SCHEMA brokercharges;
ALTER TABLE portfolio.charge_accounts SET SCHEMA brokercharges;
ALTER TABLE portfolio.charge_catalogue SET SCHEMA brokercharges;
ALTER TABLE portfolio.charge_instruments SET SCHEMA brokercharges;
ALTER TABLE portfolio.charge_schedules SET SCHEMA brokercharges;
ALTER TABLE portfolio.user_charge_amounts SET SCHEMA brokercharges;
ALTER TABLE portfolio.user_charge_lines SET SCHEMA brokercharges;
ALTER TABLE portfolio.user_charges SET SCHEMA brokercharges;

CREATE SCHEMA shared;
ALTER TABLE identity.privacy_breach_intimations SET SCHEMA shared;
ALTER TABLE identity.privacy_breach_notice_affected SET SCHEMA shared;
ALTER TABLE identity.privacy_breach_notices SET SCHEMA shared;
ALTER TABLE identity.privacy_consents SET SCHEMA shared;
ALTER TABLE identity.privacy_erasure_requests SET SCHEMA shared;
ALTER TABLE identity.privacy_grievances SET SCHEMA shared;
ALTER TABLE identity.privacy_processing_log SET SCHEMA shared;
ALTER SCHEMA identity RENAME TO auth;

DELETE FROM wealthlens.flyway_schema_history WHERE version = '81';
