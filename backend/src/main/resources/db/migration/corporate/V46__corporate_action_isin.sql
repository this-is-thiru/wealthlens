-- W-523 (D-1298): corporate actions may name the new ISIN they issue (to_isin on the action, isin on each demerged stock),
-- moving the instrument registry's dated ISINs atomically when the action is recorded (or performed, for a rename).
ALTER TABLE corporate.corporate_action ADD COLUMN to_isin VARCHAR(12);
ALTER TABLE corporate.corporate_action_demerger_stocks ADD COLUMN isin VARCHAR(12);
