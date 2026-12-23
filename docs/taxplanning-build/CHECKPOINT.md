# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-303c closed (D-1582); m1.51 on every database (D-1583).
Stage           : Session A has no item open. Session B: W-626 on m1.54 in ../wealthlens-tax (plan approved, C1a C2a C3a); W-628 merged (PR #149), not yet deployed.
Last item commit: "taxengine W-628: say when a draft's due date is not the law's — a year with intraday trades is due 31 August, and nothing told the person (D-1562)"
Branch / PR     : m1.55 from master at e6603c0b: the release records, its PR into master open; merged only on the owner's word.
Current position: m1.51 (master at 773abed4) on dev, staging, prod, at Flyway V73. Next D-row: D-1584 (to D-1589; B has D-1558 – D-1569). Next W-id: none left for session A (B has W-626 on). Next runbook §1.75 (to §1.79; B has §1.80 on); latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Read the release-records PR's run and ask the owner about the merge; then plan the next item from BACKLOG.md. Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589), W-418 (21 or 22 Sep 2023), W-210 (is any Fyers account on Prime?), what ASHOKLEYDUMMY of 2025-07-01 in prod is.
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.55
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
