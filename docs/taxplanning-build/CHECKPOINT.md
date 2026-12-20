# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-602 done (D-1464). W-603 approved (D-1463), agy builds from plans/batch-12-handoff.md. Open: W-582 (approval), W-598 – W-601, W-586f, W-586g.
Stage           : Stage 4 (build) for W-603. PR #134 gate red until W-603 (run 50628273538).
Last item commit: "portfolio W-602: keep the unexplained difference as a smaller opening when the owner asks — a backfill that derives less no longer leaves the key held for good (D-1464)"
Branch / PR     : m1.38 → PR #134 (opened 2026-12-20; pipeline not yet checked); PRs #132 (client disconnects) and #133 (m1.37 rollout record) merged into m1.38, so #134 carries them.
Current position: m1.37 (V70) on dev, staging, prod; m1.38 holds W-586e e2 – e4 (no migration; runbook §1.64, §1.65 before release). Next D-row: D-1465. Next W-id: W-604. Next runbook §1.66; latest Flyway V70.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : agy builds W-603; Claude reviews when it reports "W-603 built", then PR #134's gate must pass.
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.37 rollout: the deploy script reported CHECK on table names (it expects schema-qualified text on the search path); expect the same on m1.38.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.38
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
