# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : m1.56 is on dev, staging and prod (D-1591); W-625c (D-1590) and W-418 (D-1592) closed.
Stage           : Session A: records on m1.58; the full re-upload waits for the owner's files. Session B: PR #153 (m1.57): W-629 done, W-629b, then W-630, then a read-only report on revised returns.
Last item commit: "portfolio W-625c: rebuild a holding when a custody transfer is entered or undone late — a later sale kept units it should not have (D-1589)"
Branch / PR     : m1.58 from master at 684eabc6; one PR per session, the merges asked once when both are green, then one release.
Current position: m1.56 (master at 684eabc6) on dev, staging, prod, at Flyway V73. Next D-row: D-1594 (to D-1599; B has D-1567 – D-1569, then D-1600 – D-1619). Next W-id: none left for session A (B has W-631 on). Next runbook §1.76 (to §1.79; B has §1.80 on); latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Merge both PRs on the owner's word, then write and rehearse one release for both. When the owner's files are in ~/wealthlens-runs/tradebooks-2026: upload the full history into a second account on a local copy of prod, one broker at a time, and compare it with the current account (D-1593). Waiting on the owner: those files, a CDSL or NSDL statement (W-588, then W-589), W-210 (is any Fyers account on Prime?).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.58
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
