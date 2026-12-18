# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-592 done (D-1420) — m1.34.1 on dev, staging and prod. Next: W-593 or W-586a (owner's choice); W-595 placed.
Stage           : Owner timed m1.34.1 against the m1.33 jar on dev, same files, back to back: 40 rows ~56 s vs ~84 s; 150 rows ~2.5 – 3 min vs ~12 – 15 min; same results.
Last item commit: "docs W-592: close the broker import speed-up — m1.34.1 on every database; 40 rows 56 s vs 84 s, 150 rows about 3 min vs 13"
Branch / PR     : m1.33-runlog (PR #128 merged; tag m1.34.1 = 700ea776). Unreleased: this docs commit only.
Current position: m1.34.1 (v65) on dev, staging, prod. Next D-row: D-1421. Next W-id: W-596. Next runbook §1.59; latest Flyway V65.
Files touched   : none (untracked AGENTS.md and .DS_Store are not ours).
Next step       : Ask the owner which item next: W-593 (per-file checks, recording and pricing in the broker import), W-595 (Hikari closed-connection stall), or W-586a (opening positions).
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
