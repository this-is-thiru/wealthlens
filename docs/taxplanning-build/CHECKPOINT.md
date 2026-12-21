# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-582 approved (D-1491); agy builds from plans/batch-24-handoff.md. W-606 built (D-1490), its pipeline run to read. Open: W-599 – W-601.
Stage           : Stage 4 (build) for W-582: plan and hand-off pushed; agy builds.
Last item commit: "docs W-582: plan it and hand it to agy — a merged or gifted share sold long-term gets the listed-equity part once its previous owner's route is stated (D-1491)"
Branch / PR     : m1.38 → new PR into master (W-586f onwards); m1.38 itself is deployed (4f3cbee9).
Current position: m1.38 (V70; PR #134, merge 4f3cbee9) on dev, staging, prod since 2026-12-20.38 holds W-586e e2 – e4 (no migration; runbook §1.64, §1.65 before release). Next D-row: D-1492. Next W-id: W-607. Next runbook §1.66; latest Flyway V70.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Read W-606's pipeline run (7dd95bb6) and propose closing it; review W-582 when agy reports "W-582 built".
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.38
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
