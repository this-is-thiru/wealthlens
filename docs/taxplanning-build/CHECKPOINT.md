# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-650, one instrument record (session A), released with m1.73 and closed (D-1634). W-637, capital gains for 2023-24 (session B, D-1611), built.
Stage           : Released: W-622a, W-622b, W-540q7, W-635, W-650. On master and not in the release: W-636 (PR #170), W-637 (m1.75, its PR open); neither has a migration.
Last item commit: "taxengine W-637: work out each 2023-24 sale's gain and term — the capital gains page refused the first year with sales (D-1611)"
Branch / PR     : A: m1.76, these records. B: m1.75, W-637.
Current position: m1.73 (master at b0f2e9a7) on dev, staging, prod, at Flyway V79. Session A uses W-653 – W-659, D-1635 on, runbook §1.91 on, Flyway V80 on; B has W-642 – W-649, D-1612 – D-1619, runbook §1.81 – §1.89.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : A: plan W-540q5 (merger pricing), then W-622c (futures and options from a broker's file) and W-651. B: W-640 (indexed cost), on the owner's word. Waiting on the owner: nine funds' statements (W-652), a CDSL or NSDL statement (W-588, then W-589), W-210 (is any Fyers account on Prime?).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # A: m1.76, B: m1.75
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
