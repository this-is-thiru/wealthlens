# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : m1.41 (PR #137): W-607 closed (D-1512); W-590 closed (D-1516); W-581 closed (D-1519); W-608 closed (D-1521). Open: W-599b, W-600b, W-600c, W-601b, W-609.
Stage           : release preparation for m1.41.
Last item commit: "portfolio W-608: read the ISIN registry once per valuation seed — 15,625 single lookups would outlast the deploy's seed call on a remote database (D-1523)"
Branch / PR     : m1.41 → PR #137 into master.
Current position: m1.40 (PR #136, merge cea53a62) on dev, staging, prod, at Flyway V72. m1.41 adds V73; runbook §1.68, §1.69 after its deploy. Next D-row: D-1524. Next W-id: W-610. Next runbook §1.70; latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : PR #137 green → the owner merges it; then put the merge commit in ~/wealthlens-runs/deploy-m1.41.sh, build wealthlens-m1.41.jar from it; the owner runs the script on dev, staging, prod.
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.41
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
