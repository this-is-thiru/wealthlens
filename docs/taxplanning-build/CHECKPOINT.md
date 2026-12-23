# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : the batch on m1.56: W-625c built (D-1589); W-625b and W-303d closed (D-1588).
Stage           : Session A: W-625c built and tested; next the 2026 trades rehearsal (needs the owner's files) and the release m1.56. Session B: W-626 merged (PR #151, D-1564).
Last item commit: "portfolio W-625c: rebuild a holding when a custody transfer is entered or undone late — a later sale kept units it should not have (D-1589)"
Branch / PR     : m1.56 from master at cecc66bb; one PR for the batch, merged only on the owner's word, asked once.
Current position: m1.51 (master at 773abed4) on dev, staging, prod, at Flyway V73. Next D-row: D-1590 (B has D-1558 – D-1569). Next W-id: none left for session A (B has W-629 on). Next runbook §1.76 (to §1.79; B has §1.80 on); §1.75 waits for m1.56; latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Merge the batch on the owner's word, then write and rehearse deploy-m1.56.sh (§1.75 and W-628, W-626, W-625b, W-625c). Rehearse the 2026 tradebooks on a local copy of prod once they are in ~/wealthlens-runs/tradebooks-2026. Waiting on the owner: those files, whose test the ICICI Bank entry is (W-418), a CDSL or NSDL statement (W-588, then W-589), W-210 (is any Fyers account on Prime?).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.56
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
