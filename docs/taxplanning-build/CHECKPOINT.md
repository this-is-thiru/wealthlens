# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Session A: W-804 to W-807 committed on m1.116 (PR #226, D-1755, plans/W-804.md), B-007 repairs approved. Session B: W-745 to W-749 released with m1.98 (PR #218, D-1725 to D-1729, `plans/W-745.md`); W-750 released with m1.99 (D-1730); W-751 merged (#224, D-1731). Session A: W-719 and W-730 to W-733 (V82), W-734 to W-739 and W-760 to W-762 merged (V83); W-763 to W-767 merged; W-768 to W-781 merged (#215 to #217; D-1749, plans/W-778.md); W-782 to W-786 merged (#219, D-1750, V84, plans/W-782.md); W-787 to W-790 merged (#220, D-1751, plans/W-787.md); W-791 to W-795 merged (#222, D-1752, plans/W-791.md); W-796 to W-799 merged (#223, D-1753, V85, plans/W-796.md).
Stage           : The next release, both sessions, is the table in runbook §1. m1.99 is released; dev's four days of §1.81 and the old sales' charges of §1.82 wait for the owner.
Last item commit: "test W-804 to W-807: verify V86 and source buys against the approved rule packs"
Branch / PR     : B: m1.75. A: m1.116.
Current position: m1.99 (5c74f1bc9) on dev, staging, prod, at Flyway V84, with the same static data on each (runbook §1.92). Session A uses W-800 – W-829, D-1754 – D-1759, runbook §1.97 on, Flyway V86 on; B has its own ranges (W-689, W-700 – W-709, W-720 – W-729, W-752 – W-759, D-1681 – D-1699, D-1732 – D-1739, runbook §1.85 – §1.89).
Files touched   : clean
Next step       : B: runbook §1.95 after the start: have the 37 funds say what they hold, from NSE's and AMFI's lists, the owner confirming. A: If m1.116 is ahead of origin, obtain explicit push approval (automatic review) and push the repair to origin/m1.116. Check the latest full CI on PR #226 (W-804 to W-807, B-007). Owner approved CI repairs after run 51949907311 failed. If green, hand off to Session B for merge. Preserve B-005 and B-006 limits and runbook §1.97 (V86). W-800 (what the new design makes unused) waits until the new front end is live. The next release carries V85: runbook §1.96. B merges each green PR and prepares each release, both sessions' (owner, 2026-12-25). 4 to 5 items per PR. W-622c waits, as the owner's broker files hold no futures or options trade (to be ruled). Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : WL-A-2 runbook copy awaits explicit publication approval (automatic review). Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # A: m1.116, B: m1.75
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
