-- W-399 (D-1190, C1a – C4a): each module's tables move into a schema named after the module. ALTER TABLE … SET SCHEMA changes the
-- catalogue only — rows, indexes and constraints go with each table, nothing is copied — and the whole script is one transaction,
-- so every table moves or none does. No foreign key crosses a module (plans/W-399.md §1), so none crosses a schema afterwards.
-- wealthlens keeps flyway_schema_history only. The way back is in the deploy runbook's W-399 entry.

CREATE SCHEMA auth;
ALTER TABLE wealthlens.refresh_token_factors SET SCHEMA auth;
ALTER TABLE wealthlens.refresh_tokens SET SCHEMA auth;
ALTER TABLE wealthlens.user_details SET SCHEMA auth;

CREATE SCHEMA portfolio;
ALTER TABLE wealthlens.assets SET SCHEMA portfolio;
ALTER TABLE wealthlens.broker_import_starts SET SCHEMA portfolio;
ALTER TABLE wealthlens.held_trades SET SCHEMA portfolio;
ALTER TABLE wealthlens.instrument_aliases SET SCHEMA portfolio;
ALTER TABLE wealthlens.instrument_bond_facts SET SCHEMA portfolio;
ALTER TABLE wealthlens.instrument_fund_shares SET SCHEMA portfolio;
ALTER TABLE wealthlens.profit_and_loss SET SCHEMA portfolio;
ALTER TABLE wealthlens.trade_outcomes SET SCHEMA portfolio;
ALTER TABLE wealthlens.transactions SET SCHEMA portfolio;

CREATE SCHEMA brokercharges;
ALTER TABLE wealthlens.charge_account_billing_events SET SCHEMA brokercharges;
ALTER TABLE wealthlens.charge_accounts SET SCHEMA brokercharges;
ALTER TABLE wealthlens.charge_catalogue SET SCHEMA brokercharges;
ALTER TABLE wealthlens.charge_instruments SET SCHEMA brokercharges;
ALTER TABLE wealthlens.charge_schedules SET SCHEMA brokercharges;
ALTER TABLE wealthlens.user_charge_amounts SET SCHEMA brokercharges;
ALTER TABLE wealthlens.user_charge_lines SET SCHEMA brokercharges;
ALTER TABLE wealthlens.user_charges SET SCHEMA brokercharges;

CREATE SCHEMA corporate;
ALTER TABLE wealthlens.corporate_action SET SCHEMA corporate;
ALTER TABLE wealthlens.corporate_action_demerger_stocks SET SCHEMA corporate;
ALTER TABLE wealthlens.lastly_performed_corporate_action SET SCHEMA corporate;

CREATE SCHEMA shared;
ALTER TABLE wealthlens.privacy_breach_intimations SET SCHEMA shared;
ALTER TABLE wealthlens.privacy_breach_notice_affected SET SCHEMA shared;
ALTER TABLE wealthlens.privacy_breach_notices SET SCHEMA shared;
ALTER TABLE wealthlens.privacy_consents SET SCHEMA shared;
ALTER TABLE wealthlens.privacy_erasure_requests SET SCHEMA shared;
ALTER TABLE wealthlens.privacy_grievances SET SCHEMA shared;
ALTER TABLE wealthlens.privacy_processing_log SET SCHEMA shared;

CREATE SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_access_log SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_bank_accounts SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_document_bytes SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_document_confirmation_rejected_fields SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_document_confirmations SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_documents SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_draft_computation_law_and_exec SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_draft_computations SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_draft_revisions SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_employers SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_family_members SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_filing_drafts SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_gazette_cursor SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_gazette_lead_matched_terms SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_gazette_lead_possibly_affected SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_gazette_leads SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_job_failures SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_job_leases SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_landlords SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_lenders SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_parse_attempts SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_profile_erasures SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_profiles SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_regime_election_events SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_regime_election_history SET SCHEMA taxplanning;
ALTER TABLE wealthlens.tax_year_workspaces SET SCHEMA taxplanning;
