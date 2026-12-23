# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : m1.58 is on dev, staging and prod (D-1594); W-208b (D-1595) and W-540f3 (D-1596) closed, on m1.60.
Stage           : Session A: W-208b and W-540f3 on m1.60. Session B: W-303e (D-1600) merged with PR #155; W-631, revised returns (D-1602), on m1.61.
Last item commit: "brokercharges W-208b: add Fyers' equity rates from April 2023 and correct the April-May 2025 demat fee — earlier trades were recorded with no charges (D-1595)"
Branch / PR     : m1.60 (PR #156) with master at 4ea355c9; one PR per session, the merges asked once when both are green, then one release.
Current position: m1.58 (master at d54d62f6) on dev, staging, prod, at Flyway V73. Next D-row: D-1597 (to D-1599; B has D-1602 – D-1619). Next W-id: none left for session A (B has W-631 on). Next runbook §1.77 (to §1.79; B has §1.80 on); latest Flyway V73.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Merge PR #156 once green, then one release for W-208b, W-540f3 and W-303e with runbook §1.76 and §1.80 (one seed). Then the full Fyers history into a second account on dev, staging and prod, each on the owner's word (D-1593); its company events are entered first (`sources/2026-12-23-buyback-and-split-dates.md`), and what they do to the current account is rehearsed before that. Then Zerodha and Upstox on a local copy. Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589), W-210 (is any Fyers account on Prime?).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.58
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
