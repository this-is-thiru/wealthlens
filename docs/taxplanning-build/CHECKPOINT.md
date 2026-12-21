# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-586g g3 approved (D-1473; C5 changed by D-1474 after agy's R13 stop); agy builds from plans/batch-17-handoff.md. g1, g2 done (D-1470, D-1472). Open: W-582 (approval), W-598 – W-601, W-604 (after W-586g).
Stage           : Stage 4 (build) for W-586g g3; plan pushed to m1.38 (PR #135).
Last item commit: "docs W-586g: a reset publishes its own event, so a draft's correction ids keep naming corrections (D-1474)"
Branch / PR     : m1.38 → new PR into master (W-586f onwards); m1.38 itself is deployed (4f3cbee9).
Current position: m1.38 (V70; PR #134, merge 4f3cbee9) on dev, staging, prod since 2026-12-20.38 holds W-586e e2 – e4 (no migration; runbook §1.64, §1.65 before release). Next D-row: D-1475. Next W-id: W-605. Next runbook §1.66; latest Flyway V70.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Review W-586g g3 when agy reports "W-586g g3 built" (pasted Tests run lines stand; run only gaps).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.38
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
