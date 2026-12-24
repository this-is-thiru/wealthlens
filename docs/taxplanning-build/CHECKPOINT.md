# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : The owner's Zerodha history is on dev, staging and prod (D-1624), on m1.66, after Fyers (D-1621). Upstox is left.
Stage           : Session A: the release and load logs are on m1.69. Session B: W-627 (PR #160) and W-632 (PR #162) released with m1.66; W-634, the property section (D-1606), merged with PR #163, to be released by session A, no deploy step.
Last item commit: "taxengine W-634: give each land or building sale its own entry in the forms' property section — it was counted with other assets (D-1606)"
Branch / PR     : m1.69 with master at 82bae8f3; one PR per session, the merges asked once when both are green, then one release.
Current position: m1.66 (master at 5b68f966) on dev, staging, prod, at Flyway V73. Next D-row: D-1625 for session A (B has D-1607 – D-1619). Next W-id: none left for session A (B has W-636 on). Next runbook §1.79 (to §1.79; B has §1.81 on); latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Merge the pull request of m1.69 (records only) on the owner's word. W-540q10 (does Upstox take a depository fee on a fund sale?) needs the owner's ledger, before the Upstox load. Then the Upstox load script. W-540q7 and W-540q5 are open. Waiting on the owner: the source of the fund-sale charge in the hand entries (W-540q10), a CDSL or NSDL statement (W-588, then W-589), W-210 (is any Fyers account on Prime?).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.69
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
