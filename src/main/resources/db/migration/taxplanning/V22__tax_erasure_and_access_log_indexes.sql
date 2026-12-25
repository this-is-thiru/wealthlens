-- W-395c + W-398d (D-1134): index every unindexed lookup and delete path on tax_access_log and tax_profile_erasures.
-- tax_access_log_principal_idx (principal) already exists from V5.
CREATE INDEX tax_access_log_subject_id_idx ON tax_access_log (subject_id);
CREATE INDEX tax_access_log_read_at_idx ON tax_access_log (read_at);

CREATE INDEX tax_profile_erasures_open_profile_idx ON tax_profile_erasures (profile_id) WHERE erased_at IS NULL;
CREATE INDEX tax_profile_erasures_erased_at_idx ON tax_profile_erasures (erased_at);
CREATE INDEX tax_profile_erasures_open_requested_at_idx ON tax_profile_erasures (requested_at) WHERE erased_at IS NULL;
CREATE INDEX tax_profile_erasures_email_idx ON tax_profile_erasures (email);
