# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-637, capital gains for 2023-24 (D-1611), and W-640, the indexed cost before 23-7-2024 (D-1612), session B, built, PR #173 open. W-540q5, a merger keeps the whole cost across lots (session A, D-1635), done, merged (PR #172).
Stage           : On master and not released: W-636 (PR #170), W-540q5 (PR #172); W-637 and W-640 wait on their PR. None has a migration. m1.73 is released.
Last item commit: "taxengine W-640: index the cost of a long-term sale before 23-7-2024 — the gains page showed those gains too high (D-1612)"
Branch / PR     : A: m1.78 (W-651's plan). B: m1.75, PR #173 (W-637, W-640); m1.80 (W-638, W-609) in ../wealthlens-m180.
Current position: m1.73 (master at b0f2e9a7) on dev, staging, prod, at Flyway V79. Session A uses W-653 – W-659, D-1636 on, runbook §1.91 on, Flyway V80 on; B has W-642 – W-649, D-1613 – D-1619, runbook §1.81 – §1.89.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : A: W-651, on the owner's approval, then W-622c (futures and options from a broker's file). B: W-638 and W-609 on m1.80, plan approved. Waiting on the owner: nine funds' statements (W-652), a CDSL or NSDL statement (W-588, then W-589), W-210 (is any Fyers account on Prime?).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # A: m1.78, B: m1.75
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
