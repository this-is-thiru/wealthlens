# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Session B: W-740 to W-744 merged (D-1720 to D-1724, `plans/W-740.md`). Session A: W-719 and W-730 to W-733 (V82), W-734 to W-739 and W-760 to W-762 merged (V83); W-763 to W-767 merged; W-768 to W-772 (#215), W-773 to W-777 (#216), W-778 to W-781 (#217), W-782 to W-786 (`m1.111`, D-1750, V84, plans/W-782.md).
Stage           : The next release, both sessions, is the table in runbook §1. m1.97 is released; dev's four days of §1.81 and the old sales' charges of §1.82 wait for the owner.
Last item commit: "portfolio W-782 to W-786: require a kind for every stock and what each fund holds, and split money by it — a gold fund and a gold bond are both gold (D-1750)"
Branch / PR     : B: m1.75. A: m1.111, based on m1.110 (#217).
Current position: m1.97 (5b4948dac) on dev, staging, prod, at Flyway V83, with the same static data on each (runbook §1.92). Session A uses W-760 – W-786, D-1740 – D-1759, runbook §1.96 on, Flyway V85 on; B has its own ranges (W-689, W-700 – W-709, W-720 – W-729, W-745 – W-759, D-1681 – D-1699, D-1725 – D-1739, runbook §1.85 – §1.89).
Files touched   : none.
Next step       : A: open the PR of m1.111 once #217 is merged. B: merge #215, #216 and #217 in that order. Resume W-745 to W-749 from the session B resume point. B merges each green PR and prepares each release, both sessions' (owner, 2026-12-25). 4 to 5 items per PR. W-622c waits, as the owner's broker files hold no futures or options trade (to be ruled). Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : WL-A-2 runbook copy awaits explicit publication approval (automatic review). Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # A: m1.111, B: m1.75
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
