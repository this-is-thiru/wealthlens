# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-586a (opening positions), plan approved (D-1425): plans/W-586a.md, C1 – C6.
Stage           : Plan committed; Codex builds next.
Last item commit: "docs W-586a: approve the opening-positions plan — a stated holding on a date, replayed as a credit; Codex builds next"
Branch / PR     : m1.33-runlog; no open PR (m1.35 merged as eb827aac).
Current position: m1.35 (v65) on dev, staging, prod. Next D-row: D-1426. Next W-id: W-596. Next runbook §1.59; latest Flyway V65 (W-586a adds V66).
Files touched   : none (untracked AGENTS.md and .DS_Store are not ours).
Next step       : Codex builds W-586a from plans/W-586a.md (C1 – C6 and its Tests list), runs validate and the named tests, stops before commit and reports.
Rules learned   : Coordinator plans & reviews; Codex (from 2026-12-18, was OpenCode) executes approved batches and stops before commit. PR CI unit/integration jobs can show success because failure.ignore=true; the gate job is the failure signal. A speed change is timed against the old jar on the same day, back to back, same file. Adding constructor dependencies breaks Mockito @InjectMocks tests that lack the new mocks; run tests naming changed classes before commit. At most two subagents at a time.
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.33-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
