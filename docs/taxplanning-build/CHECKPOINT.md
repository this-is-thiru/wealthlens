# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : m1.62 is on dev, staging and prod with one set of 45 company events (W-540q6, D-1620).
Stage           : Session A: W-540q6 closed, its records on m1.63. Session B: W-627, ITR-3's boxes (D-1603, D-1604), merged with PR #160; W-632, listed securities' own section (D-1605), closed on m1.66. Both to be released by session A; no deploy step.
Last item commit: "taxengine W-632: put a listed bond's long-term gain in the forms' listed section — it was counted with other assets (D-1605)"
Branch / PR     : m1.63 with master at e41db437; one PR per session, the merges asked once when both are green, then one release.
Current position: m1.62 (master at e41db437) on dev, staging, prod, at Flyway V73. Next D-row: D-1621 for session A (B has D-1606 – D-1619). Next W-id: none left for session A (B has W-635 on). Next runbook §1.78 (to §1.79; B has §1.81 on); latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Merge the pull request of m1.63 on the owner's word. The owner creates the second account on dev; then the full Fyers history into it on dev, staging and prod, each on the owner's word after a backup (D-1593); Zerodha and Upstox on a local copy first (check Reliance and Jio Financial at Upstox). W-540q7 and W-540q5 are open. Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589), W-210 (is any Fyers account on Prime?).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.63
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
