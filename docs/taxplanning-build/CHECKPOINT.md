# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-592 — broker import round trips. W-592a (D-1417) and W-592b (D-1418) done; W-593 placed.
Stage           : W-592b committed after review (7 equivalence cases, 147 integration tests). PR from m1.33-runlog to master opened; waiting on the pipeline's gate job.
Last item commit: "portfolio W-592b: record a broker file per holding family and replay each holding once — 19.7 → 14.4 statements a row, 164 → 19 transactions"
Branch / PR     : m1.33-runlog (from master 04e90c29 / tag m1.33), PR open to master. Unreleased: W-592a, W-592b (no schema or data change; Hibernate batching on).
Current position: m1.33 (v65) on dev, staging, prod. Next D-row: D-1419. Next W-id: W-594. Next runbook §1.59; latest Flyway V65.
Files touched   : none (untracked AGENTS.md and .DS_Store are not ours).
Next step       : Pipeline gate green → owner merges, tags m1.34, deploys dev first and times a 150-row import (W-592's last step), then staging, prod. Then W-586a (opening positions) or W-593. W-585 and W-582 stay open.
Rules learned   : Coordinator plans & reviews; Codex (from 2026-12-18, was OpenCode) executes approved batches and stops before commit. PR CI unit/integration jobs can show success because failure.ignore=true; the gate job is the failure signal. Custody transfers replay per key with outward reservations; gifts use V61 previous owner date/counterparty holder and refuse ESOP lots under 1961 s.47(iii). Adding constructor dependencies breaks Mockito @InjectMocks tests that lack the new mocks; run tests naming changed classes before commit. Zerodha external tradebook reuses the 13-column header; IPO rows have blank ISIN and Trade ID/Order ID IPO, so classify by row shape. A unit fixture that uses the buy id as the lot id, or zero charges, hides replay defects: test live, then rebuild, and expect no difference. At most two subagents at a time.
Flags for owner : The limits on mergers, conversions, calls, lapses, renames and holder merges ended with m1.33. Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.33-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
