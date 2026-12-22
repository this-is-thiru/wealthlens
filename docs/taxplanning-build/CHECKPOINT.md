# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-208 (BSE rate cards) built (D-1526, D-1527), plans/W-208.md; m1.41 on every database (D-1524); branch m1.42, no PR yet.
Stage           : built and tested locally; waits on the owner's review and the pipeline, then closes.
Last item commit: "brokercharges W-208: price BSE share trades on cards of their own — BSE charges Rs 375 per crore, Rs 300 from 1-1-2027, not NSE's rate (D-1526, D-1527)"
Branch / PR     : m1.42, from master 072c1b52; its PR opens with its first code commit.
Current position: m1.41 (PR #137, merge 072c1b52) on dev, staging, prod, at Flyway V73. Next D-row: D-1528. Next W-id: W-611. Next runbook §1.71; latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Open the m1.42 PR, read its run, close W-208 when both tiers pass; then release m1.42 (runbook §1.70).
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
