# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-303b committed, closes on a green run (D-1579); W-619 and W-625 closed (D-1578); m1.48 on every database (D-1571).
Stage           : The m1.51 pull request's run on W-303b; W-303c's plan next. Session B: m1.52, closes W-600c, then plans W-082e, in ../wealthlens-tax.
Last item commit: "brokercharges W-303b: charge both shipped exit loads as the scheme documents state them, a tenth of each purchase free — the shipped loads were invented (D-1579)"
Branch / PR     : m1.51 from master at 6c1d9b9f, its PR into master open; merged only on the owner's word.
Current position: m1.48 (master at ad2d39cd) on dev, staging, prod, at Flyway V73. Next D-row: D-1580 (to D-1589; B has D-1558 – D-1569). Next W-id: none left for session A (B has W-626 on). Next runbook §1.74 (to §1.79; B has §1.80 on); latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Read the m1.51 PR's run; green: close W-303b and ask the owner about the merge. Then plan W-303c: the exit loads of the other funds held, from their scheme documents, and HDFC Liquid's SID of 25 November 2026. Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589), W-418 (21 or 22 Sep 2023), W-210 (is any Fyers account on Prime?), what ASHOKLEYDUMMY of 2025-07-01 in prod is.
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.51
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
