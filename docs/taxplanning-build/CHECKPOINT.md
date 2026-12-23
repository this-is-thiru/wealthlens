# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : the batch on m1.55: W-625b (D-1584), W-303d (D-1585), W-418 read (D-1586), W-218 and W-222 closed (D-1587).
Stage           : Session A: built and tested, one pull request (#150) for the batch. Session B: W-626 on m1.54 in ../wealthlens-tax (plan approved, C1a C2a C3a); W-628 merged (PR #149), not yet deployed.
Last item commit: "portfolio W-625b: price a fund's later sales again after a late gift or opening — the sale kept the exit load of units it no longer takes (D-1584)"
Branch / PR     : m1.55 from master at e6603c0b, PR #150: the m1.51 release records and the batch; merged only on the owner's word, asked once.
Current position: m1.51 (master at 773abed4) on dev, staging, prod, at Flyway V73. Next D-row: D-1588 (to D-1589; B has D-1558 – D-1569). Next W-id: none left for session A (B has W-626 on). Next runbook §1.76 (to §1.79; B has §1.80 on); §1.75 waits for the next release; latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Read PR #150's run and ask the owner about the merge; then plan the next batch from BACKLOG.md. Waiting on the owner: what the ICICI Bank entry of September 2023 is (W-418), a CDSL or NSDL statement (W-588, then W-589), W-210 (is any Fyers account on Prime?), which old backups to delete.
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
