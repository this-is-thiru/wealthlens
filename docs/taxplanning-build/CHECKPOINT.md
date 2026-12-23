# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-618 committed, closes on a green run (D-1573); W-624 closed (D-1574); W-619 being planned; m1.48 on every database (D-1571).
Stage           : PR #145's run on W-618; W-619's plan next for the owner's word. Session B: m1.50 from master, W-600c, in ../wealthlens-tax.
Last item commit: "portfolio W-618: price a corrected delivery trade again before the rebuild — its cost and profit kept the charges of the old figures (D-1573)"
Branch / PR     : m1.49, PR #145 (W-624, W-618), to be merged when green on the owner's word of 2026-12-23; master at ad2d39cd.
Current position: m1.48 (master at ad2d39cd) on dev, staging, prod, at Flyway V73. Next D-row: D-1575 (to D-1589; B has D-1557 – D-1569). Next W-id: none left for session A (B has W-620 on; W-625 on is unclaimed). Next runbook §1.73 (to §1.79; B has §1.80 on); latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Read PR #145's run; green: merge it and close W-618 on a new branch from master. Then W-619's plan. Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589), W-418 (21 or 22 Sep 2023), W-210 (is any Fyers account on Prime?), what ASHOKLEYDUMMY of 2025-07-01 in prod is.
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.49
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
