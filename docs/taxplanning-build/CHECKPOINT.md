# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-617 built and committed, closes on a green run; W-615 closed (D-1547).
Stage           : W-617 on PR #143. Session B: W-448 and W-620 committed, W-460 under way, then W-600c on m1.45 in ../wealthlens-tax (D-1542); its resume point is its item's plan.
Last item commit: "portfolio W-617: show the day's intraday profit after its computed charges — the list took the charges typed in, usually none (D-1547)"
Branch / PR     : m1.47, PR #143 into master (open; run 51109401947 on a1700ace green).
Current position: m1.42 (PR #138, merge 219ea0b1) on dev, staging, prod, at Flyway V73. Next D-row: D-1548 (to D-1549; B has D-1553 – D-1569). Next W-id: W-618 (to W-619; B has W-620 on). Next runbook §1.73 (to §1.79; B has §1.80 on); latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Close W-617 on PR #143's green run; the owner said to merge it then. Session B connects W-615 (W-621). master holds unreleased tax changes from PR #139 (no migration, no runbook entry): proposed for release with the intraday work. Waiting on the owner: W-616 (intraday at Zerodha or Upstox?), W-210 (is any Fyers account on Prime?), W-418 (21 or 22 Sep 2023), W-588 (a CDSL or NSDL statement).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.47
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
