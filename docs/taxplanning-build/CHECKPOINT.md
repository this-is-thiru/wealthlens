# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-592 — broker import round trips. W-592a done (D-1417); W-592b next.
Stage           : W-592b Gate 1 PASSES on today's code (6 of 6, run by Claude on OrbStack). Harness fixes: execution time left out of the route comparison (the row route cannot carry it, AssetRequest.java:116 @JsonIgnore) and checked on its own; embedded action audit stamps dropped; empty list/map compared as null (both routes store "none" differently today).
Last item commit: "portfolio W-592b Gate 1: compare a broker import with the row route on six cases — the per-key path must record the same"
Branch / PR     : m1.33-runlog (from master 04e90c29 / tag m1.33), no PR yet. Unreleased: W-592a (no schema or data change).
Current position: m1.33 (v65) on dev, staging, prod. Next D-row: D-1418. Next W-id: W-593. Next runbook §1.59; latest Flyway V65.
Files touched   : none (untracked AGENTS.md and .DS_Store are not ours).
Next step       : Codex builds W-592b Gate 2, then Gate 3, from plans/W-592.md; stop and report at a gate it cannot pass; stop before commit. Its sandbox has no Docker: Claude runs the integration tests at each gate. Then W-586a. W-585 and W-582 stay open.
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
