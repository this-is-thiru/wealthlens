# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-586d closed (D-1444); batch 6 complete. Open: W-582 (approval), W-586e e2 – e4 (plans), W-598 – W-601.
Stage           : Stage 6 done for W-586d. PR #131 (m1.37; V67 – V70) merged on 2026-12-19; unit, integration, and gate passed in run 50451455166.
Last item commit: "taxengine W-586d: cost pre-2018 listed equity at its 31-Jan-2018 value where higher — registered per instrument, per sale, on the split basis"
Branch / PR     : m1.33-runlog; PR #131 merged into master as d9e4d1b5.
Current position: m1.37 smoke-tested at V70 on dev, staging and prod; 0 failed migrations and 0 missing valuation candidates. Next D-row D-1445, W-id W-602, runbook §1.64.
Files touched   : none pending (untracked AGENTS.md and .DS_Store are not ours).
Next step       : Owner chooses W-586e e2 or W-582. The deploy script reported CHECK because its table-name comparisons expect schema-qualified text on the configured search path.
Rules learned   : A new Flyway migration must be appended to FlywaySchemaBaselineIntegrationTest's list (PR #130 gate). Coordinator plans & reviews; Codex builds and stops before commit; the PR gate job is the failure signal.
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.33-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
