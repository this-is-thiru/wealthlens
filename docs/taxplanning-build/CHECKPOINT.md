# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-586f approved (D-1466); agy builds from plans/batch-13-handoff.md. Open: W-582 (approval), W-598 – W-601, W-586g.
Stage           : Stage 4 (build) for W-586f; m1.38 release in progress (owner runs deploy-m1.38.sh dev, staging, prod).
Last item commit: "docs W-586f: plan proving a long backfill is order-free, overlap-safe and rebuilt once per holding, and hand it to agy (D-1466)"
Branch / PR     : m1.38 → PR #134 (green on 0f838322, run 50633790666); merging for the m1.38 release (owner: "sure, go release", 2026-12-20).
Current position: m1.37 (V70) on dev, staging, prod; m1.38 holds W-586e e2 – e4 (no migration; runbook §1.64, §1.65 before release). Next D-row: D-1467. Next W-id: W-604. Next runbook §1.66; latest Flyway V70.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : agy builds W-586f; Claude reviews when it reports "W-586f built". Check run 50633790666 meanwhile.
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
