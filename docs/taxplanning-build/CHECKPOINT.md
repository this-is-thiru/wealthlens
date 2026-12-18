# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-593 (D-1424) and W-595 (D-1423) closed; m1.35 on every database. Next: W-586a (opening positions).
Stage           : Close-out committed; runbook republished to WL-A-2.
Last item commit: "docs W-593 W-595: close m1.35 — on every database; dev 40 rows ~27 s, 150 rows ~42 s after 10 min idle, no stall"
Branch / PR     : m1.33-runlog; no open PR (PR #129 merged as m1.35, eb827aac).
Current position: m1.35 (v65) on dev, staging, prod. Next D-row: D-1425. Next W-id: W-596. Next runbook §1.59; latest Flyway V65.
Files touched   : none (untracked AGENTS.md and .DS_Store are not ours).
Next step       : Plan W-586a (opening positions) from the mid-history PRD (D-1415): read its backlog row and the PRD, probe, write the plan, owner approves, Codex builds.
Rules learned   : Coordinator plans & reviews; Codex (from 2026-12-18, was OpenCode) executes approved batches and stops before commit. PR CI unit/integration jobs can show success because failure.ignore=true; the gate job is the failure signal. A speed change is timed against the old jar on the same day, back to back, same file — a baseline from another day misled m1.34. Measure on the real file shape (many stocks, 1 – 3 rows each, held rows). Adding constructor dependencies breaks Mockito @InjectMocks tests that lack the new mocks; run tests naming changed classes before commit. At most two subagents at a time.
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.33-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
