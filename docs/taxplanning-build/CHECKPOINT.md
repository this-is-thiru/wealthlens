# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : The owner's second account holds the full Fyers history on dev, staging and prod (D-1593, D-1621), on m1.62.
Stage           : Session A: the Fyers loads are done, their records on m1.65. Session B: W-627a (D-1603) on m1.64, PR #160, not merged.
Last item commit: "corporate W-540q4: carry a part-share's cost to the share it completes in a demerger — the total cost rose when lots shared a new share (D-1598)"
Branch / PR     : m1.65 from master at 2f2efe78; one PR per session, the merges asked once when both are green, then one release.
Current position: m1.62 (master at e41db437) on dev, staging, prod, at Flyway V73. Next D-row: D-1622 for session A (B has D-1603 – D-1619). Next W-id: none left for session A (B has W-632 on). Next runbook §1.78 (to §1.79; B has §1.81 on); latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Merge the pull request of m1.65 on the owner's word. The importer refuses the owner's real Zerodha and Upstox files (D-1621): on the owner's word, place that fix (suggested W-540q8), plan it, stop for approval. After its release: Zerodha and Upstox on a local copy (check Reliance and Jio Financial at Upstox), then dev, staging and prod. W-540q7 and W-540q5 are open. Waiting on the owner: the JPL credit date, a CDSL or NSDL statement (W-588, then W-589), W-210 (is any Fyers account on Prime?).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.65
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
