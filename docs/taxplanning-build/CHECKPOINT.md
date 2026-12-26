# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Session B: W-745 to W-749 released with m1.98 (PR #218, D-1725 to D-1729, `plans/W-745.md`). Session A: W-719 and W-730 to W-733 (V82), W-734 to W-739 and W-760 to W-762 merged (V83); W-763 to W-767 merged; W-768 to W-781 merged (#215 to #217; D-1749, plans/W-778.md).
Stage           : The next release, both sessions, is the table in runbook §1. m1.98 is released; dev's four days of §1.81 and the old sales' charges of §1.82 wait for the owner.
Last item commit: "portfolio, tax W-745 to W-749: count what a clear-out or merge would touch, rename and delete drafts, delete saved people and accounts, refuse a draft where only gains are worked out — mistakes could not be tidied up or looked at first (D-1725 to D-1729)"
Branch / PR     : B: m1.75. A: m1.110 (merged).
Current position: m1.98 (0e46d89ad) on dev, staging, prod, at Flyway V83, with the same static data on each (runbook §1.92). Session A uses W-760 – W-781, D-1740 – D-1759, runbook §1.95 on, Flyway V84 on; B has its own ranges (W-689, W-700 – W-709, W-720 – W-729, W-750 – W-759, D-1681 – D-1699, D-1730 – D-1739, runbook §1.85 – §1.89).
Files touched   : none.
Next step       : B: merge A's PR #219 (V84) when green; before its release, clear the stocks with no kind (staging five, prod one; runbook §1.95 comes with #219); propose W-750 (a merge moves the profit and loss years, held trades and corrections too). B merges each green PR and prepares each release, both sessions' (owner, 2026-12-25). 4 to 5 items per PR. W-622c waits, as the owner's broker files hold no futures or options trade (to be ruled). Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : WL-A-2 runbook copy awaits explicit publication approval (automatic review). Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # A: m1.110, B: m1.75
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.