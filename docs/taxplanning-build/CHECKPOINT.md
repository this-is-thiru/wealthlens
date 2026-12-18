# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : m1.33 DEPLOYED on dev, staging and prod (2026-12-16, D-1414); runbook §1.55 – §1.58 logged and removed (W-567, W-580, W-584 done).
Stage           : PR #126 merged by the owner (04e90c29, tag m1.33). No release pending.
Last item commit: "portfolio W-583: order a buyback pair's sale before its buy — the window was never reached when Fyers listed the buy first"
Branch / PR     : m1.33-runlog (from master 04e90c29 / tag m1.33), no PR yet. Unreleased: nothing but this run log.
Current position: m1.33 (v65) on dev, staging, prod. Next D-row: D-1417. Next W-id: W-593. Next runbook §1.59; latest Flyway V65.
Files touched   : none once the docs commit is in. Untracked, not ours: AGENTS.md, .DS_Store.
Next step       : Codex builds W-592a from plans/W-592.md (approved, D-1416) and stops before commit; Claude reviews; then Claude runs the W-592b probe (one writer at a time); then W-586a (opening positions) in the §2 template from reviews/2026-12-18-mid-history-onboarding-prd.md; W-585 and W-582 stay open.
Rules learned   : Coordinator plans & reviews; Codex (from 2026-12-18, was OpenCode) executes approved batches and stops before commit. PR CI unit/integration jobs can show success because failure.ignore=true; the gate job is the failure signal. Custody transfers replay per key with outward reservations; gifts use V61 previous owner date/counterparty holder and refuse ESOP lots under 1961 s.47(iii). Adding constructor dependencies breaks Mockito @InjectMocks tests that lack the new mocks; run tests naming changed classes before commit. Zerodha external tradebook reuses the 13-column header; IPO rows have blank ISIN and Trade ID/Order ID IPO, so classify by row shape. A unit fixture that uses the buy id as the lot id, or zero charges, hides replay defects: test live, then rebuild, and expect no difference. At most two subagents at a time.
Flags for owner : The limits on mergers, conversions, calls, lapses, renames and holder merges ended with m1.33. Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.32-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
