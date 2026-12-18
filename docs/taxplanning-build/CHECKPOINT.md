# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-595 built and reviewed (D-1421); socketTimeout 30 s. Release m1.34.2 next.
Stage           : Committed after review; silent query fails at 30,013 ms, dead idle connection replaced in 19 ms; integration 6/0, unit 33/0, validate passed.
Last item commit: "shared W-595: give a silent PostgreSQL socket a 30 s read deadline — a dev import row waited 73 s with no limit"
Branch / PR     : m1.33-runlog; unreleased: the W-592 close-out docs and W-595. PR to master next.
Current position: m1.34.1 (v65) on dev, staging, prod. Next D-row: D-1422. Next W-id: W-596. Next runbook §1.59; latest Flyway V65.
Files touched   : none (untracked AGENTS.md and .DS_Store are not ours).
Next step       : PR to master; gate green → merge, tag m1.34.2, build its jar, deploy-m1.34.2.sh; owner deploys dev, waits 10 min idle, imports the 40-row file; then staging, prod; close W-595. Then W-593.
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
