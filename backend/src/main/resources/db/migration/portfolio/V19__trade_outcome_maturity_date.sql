-- W-437b (D-1086): the lot's maturity date, as recorded on its buy, kept beside each disposal of it — a sovereign gold bond's
-- redemption is not a transfer in TY 2026-27 only if held till maturity (Income-tax Act, 2025 s.70(1)(x) as substituted by the
-- Finance Act, 2026 s.43), and trade_outcomes is the only record the tax side reads a disposal from. Written from the lot at the
-- sale; rows written before it stay null, and a TY 2026-27 redemption with none is refused naming the fact.
ALTER TABLE trade_outcomes ADD COLUMN maturity_date DATE;
