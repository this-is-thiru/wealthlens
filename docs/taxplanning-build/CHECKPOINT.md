# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : m1.60 is on dev, staging and prod (D-1599); W-540q3 (D-1597) and W-540q4 (D-1598) closed, on m1.62.
Stage           : Session A: W-540q3 and W-540q4 on m1.62. Session B: W-631, revised returns (D-1602), merged with PR #157.
Last item commit: "corporate W-540q4: carry a part-share's cost to the share it completes in a demerger — the total cost rose when lots shared a new share (D-1598)"
Branch / PR     : m1.62 with master at 7873f127; one PR per session, the merges asked once when both are green, then one release.
Current position: m1.60 (master at 92a7a327) on dev, staging, prod, at Flyway V73. Next D-row: D-1620 for session A (B has D-1603 – D-1619). Next W-id: none left for session A (B has W-632 on). Next runbook §1.77 (to §1.79; B has §1.81 on); latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Merge the pull request of m1.62 on the owner's word. Then W-540q6: a release with the 45 company events, the wrong dates and the exchanges' lists, as a runbook step for each database (`~/wealthlens-runs/events-2022-on.json`, rehearsed locally; deleting staging's test entry is confirmed first). Then the full Fyers history into a second account on dev, staging and prod, each on the owner's word (D-1593); Zerodha and Upstox on a local copy. Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589), W-210 (is any Fyers account on Prime?).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.62
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
