# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-603 done (D-1465); W-602 done (D-1464). Open: W-582 (approval), W-598 – W-601, W-586f, W-586g.
Stage           : between items; m1.38 → PR #134 awaiting a green pipeline (the deadlock that failed run 50628273538 is fixed).
Last item commit: "portfolio W-603: check for an opening without the key lock at intake and again under it — the intake lock deadlocked with a corporate-action perform (D-1465)"
Branch / PR     : m1.38 → PR #134 (opened 2026-12-20; pipeline not yet checked); PRs #132 (client disconnects) and #133 (m1.37 rollout record) merged into m1.38, so #134 carries them.
Current position: m1.37 (V70) on dev, staging, prod; m1.38 holds W-586e e2 – e4 (no migration; runbook §1.64, §1.65 before release). Next D-row: D-1466. Next W-id: W-604. Next runbook §1.66; latest Flyway V70.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Check PR #134's pipeline on this commit; then the owner picks the next item (W-586f, W-586g, W-582, W-598 – W-601) or the m1.38 release.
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
