# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-594 done (D-1419) — m1.34.1 removes the per-stock replay path. W-592 open for the owner's dev timing.
Stage           : W-594 committed after review; real-shape 40 rows: m1.33 1,437 statements / 164 transactions, m1.34.1 977 / 53. PR to master opened; waiting on the gate job.
Last item commit: "portfolio W-594: remove the per-stock replay path from the broker import — m1.34 was slower on a real file (40 rows 55 s vs 44 s)"
Branch / PR     : m1.33-runlog; PR open to master for m1.34.1. Unreleased: W-594.
Current position: m1.34 (v65) on dev; m1.33 (v65) on staging, prod. Next D-row: D-1420. Next W-id: W-595. Next runbook §1.59; latest Flyway V65.
Files touched   : none (untracked AGENTS.md and .DS_Store are not ours).
Next step       : Gate green → merge, tag m1.34.1, build its jar, deploy-m1.34.1.sh; owner deploys dev and times the 40-row file (expect ~30 s), then staging and prod (from m1.33). Then W-593 or W-586a.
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
