# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Upstox's and Zerodha's rates before April 2025 (W-540q9, D-1623), after the importer fix (W-540q8, D-1622); the full Fyers history is on dev, staging and prod (D-1621), on m1.62.
Stage           : Session A: the Fyers loads are done, their records on m1.65. Session B: W-627, ITR-3's boxes (D-1603, D-1604), merged with PR #160; W-632, listed securities' own section (D-1605), merged with PR #162; W-634, the property section (D-1606), on m1.67. All to be released by session A; no deploy step.
Last item commit: "taxengine W-634: give each land or building sale its own entry in the forms' property section — it was counted with other assets (D-1606)"
Branch / PR     : m1.67 (session B) from master at 5b68f966, which holds m1.65 (#161); one PR per session, then one release.
Current position: m1.62 (master at e41db437) on dev, staging, prod, at Flyway V73. Next D-row: D-1624 for session A (B has D-1607 – D-1619). Next W-id: none left for session A (B has W-636 on). Next runbook §1.79 (to §1.79; B has §1.81 on); latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Session B: merge m1.67 once its full run is green (owner: "sure"). Session A: a release with runbook §1.78. W-540q10 (does Upstox take a depository fee on a fund sale?) needs the owner's ledger, before the Upstox load. Then the load scripts for dev, staging and prod. W-540q7 and W-540q5 are open. Waiting on the owner: the credit dates of JPL and of the two Upstox allotments, a CDSL or NSDL statement (W-588, then W-589), W-210 (is any Fyers account on Prime?).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.67
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
