# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-612 (Maven retries longer) and W-613 (sample rate-card requests) committed, close on a green run (D-1540, D-1541); m1.42 on every database (D-1539).
Stage           : none open in session A. Session B builds tax items on m1.43 in ../wealthlens-tax (D-1532); its resume point is its item's plan.
Last item commit: "build W-612, W-613: wait longer when Maven Central refuses a download and keep sample requests off shipped rate cards — two runs failed on 429, and one request moved a real card's end date on dev (D-1540, D-1541)"
Branch / PR     : m1.44, its PR into master open.
Current position: m1.42 (PR #138, merge 219ea0b1) on dev, staging, prod, at Flyway V73. Next D-row: D-1542 (to D-1549; B has D-1550 on). Next W-id: W-614. Next runbook §1.73 (to §1.79; B has §1.80 on); latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Read the m1.44 PR's run; when green close W-612 and W-613 (D-1542). Waiting on the owner: W-210 (is any Fyers account on Prime?), W-418 (21 or 22 Sep 2023), W-588 (a CDSL or NSDL statement).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.44
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
