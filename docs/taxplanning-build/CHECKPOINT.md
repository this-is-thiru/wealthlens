# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-593 (D-1422) and W-595 (D-1421) built and reviewed; release together as m1.35 (PR #129).
Stage           : Committed after review. Statements a row 19.8 → 8.3 (150 rows), 24.5 → 13.1 (real shape). Integration 71/0, unit 118/0, validate passed.
Last item commit: "portfolio W-593: a broker import reads its keys, locks, dates, ISINs and held rows once per file or group — 19.8 → 8.3 statements a row"
Branch / PR     : m1.33-runlog; PR #129 retitled m1.35 (W-592 close-out docs, W-595, W-593); pipeline rerunning.
Current position: m1.34.1 (v65) on dev, staging, prod. Next D-row: D-1423. Next W-id: W-596. Next runbook §1.59; latest Flyway V65.
Files touched   : none (untracked AGENTS.md and .DS_Store are not ours).
Next step       : PR #129 gate green → merge, tag m1.35, build its jar, deploy-m1.35.sh; owner deploys dev, waits 10 min idle, imports the 40-row file and times 40/150 rows against the m1.34.1 jar; then staging, prod; close W-595 and W-593. Then W-586a.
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
