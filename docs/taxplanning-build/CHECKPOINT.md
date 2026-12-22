# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-308 and W-307 committed, close on a green run (D-1537); W-212 closed (D-1536); m1.41 on every database (D-1524).
Stage           : stage 4 for W-308 / W-307. Session B builds tax items on m1.43 in ../wealthlens-tax (D-1532); its resume point is its item's plan.
Last item commit: "brokercharges W-308, W-307: bill once when maintenance runs overlap and forget resolved rate cards after 5 minutes — the second run answered 500, and a stale card could last until a restart (D-1537)"
Branch / PR     : m1.42, PR #138 into master (open; run 51071058206 on d90b7de5 green).
Current position: m1.41 (PR #137, merge 072c1b52) on dev, staging, prod, at Flyway V73. Next D-row: D-1538 (to D-1549; B has D-1550 on). Next W-id: W-612. Next runbook §1.73 (to §1.79; B has §1.80 on); latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Close W-308 / W-307 when their PR #138 run is green; plan the next startable charges or portfolio item. W-210 waits on the owner: is any Fyers account on Prime? deploy-m1.42.sh also applies the two maintenance cards (§1.71) and Zerodha's three delivery cards (§1.72). The m1.42 release waits on the owner's word: the owner merges PR #138. Then build wealthlens-m1.42.jar from the merge commit and write ~/wealthlens-runs/deploy-m1.42.sh from deploy-m1.41.sh (no migration, stays v73; §1.70 seed creates 13, then 0; rate cards 40/39/39 -> 53/52/52; dry runs 0/251/272); the owner runs dev, staging, prod, before entering BSE trades. After that: W-418 (owner looks up 21 or 22 Sep 2023) or W-588 (owner's CDSL/NSDL statement).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.42
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
