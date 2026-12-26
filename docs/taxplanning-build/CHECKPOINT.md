# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Session B: W-745 to W-749 released with m1.98 (PR #218, D-1725 to D-1729, `plans/W-745.md`); W-750 (D-1730). Session A: W-719 and W-730 to W-733 (V82), W-734 to W-739 and W-760 to W-762 merged (V83); W-763 to W-767 merged; W-768 to W-781 merged (#215 to #217; D-1749, plans/W-778.md); W-782 to W-786 merged (#219, D-1750, V84, plans/W-782.md); W-787 to W-790 merged (#220, D-1751, plans/W-787.md); W-791 to W-795 (`m1.113`, D-1752, plans/W-791.md).
Stage           : The next release, both sessions, is the table in runbook §1. m1.98 is released; dev's four days of §1.81 and the old sales' charges of §1.82 wait for the owner.
Last item commit: "portfolio W-791 to W-795: work out any figure of a loan with its payments and what a change saves, and project a SIP — asking for the rate answered the rate that was sent (D-1752)"
Branch / PR     : B: m1.75. A: m1.113.
Current position: m1.98 (0e46d89ad) on dev, staging, prod, at Flyway V83, with the same static data on each (runbook §1.92). Session A uses W-760 – W-799, D-1740 – D-1759, runbook §1.96 on, Flyway V85 on; B has its own ranges (W-689, W-700 – W-709, W-720 – W-729, W-751 – W-759, D-1681 – D-1699, D-1731 – D-1739, runbook §1.85 – §1.89).
Files touched   : none.
Next step       : B: before the next release (V84), settle the stocks with no kind by runbook §1.95: staging five, prod one, every one of them used by trades, so each is marked a company share (owner, 2026-12-26); rehearse m1.99; merge A's `m1.113` when green. A: W-796 to W-799, the obsolete tables and code, as a draft PR that waits for the owner's word (`m1.114`, approved 2026-12-26). B merges each green PR and prepares each release, both sessions' (owner, 2026-12-25). 4 to 5 items per PR. W-622c waits, as the owner's broker files hold no futures or options trade (to be ruled). Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : WL-A-2 runbook copy awaits explicit publication approval (automatic review). Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # A: m1.113, B: m1.75
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
