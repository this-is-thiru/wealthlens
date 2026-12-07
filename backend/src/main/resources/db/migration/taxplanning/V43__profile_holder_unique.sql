-- W-481 (D-1296): one active profile of an account names a given account holder (W-485, D-1272 C3a). The service's read before
-- its write let two saves at once both pass; the index holds the rule as tax_profiles_pan_idx (V14) holds the PAN's, over
-- profiles not held for erasure. A profile naming no holder is untouched: a null equals no other.
CREATE UNIQUE INDEX tax_profiles_account_holder_idx ON taxplanning.tax_profiles (email, account_holder_id) WHERE erasure_requested_at IS NULL;
