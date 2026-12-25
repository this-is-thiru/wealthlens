# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Session A: W-695, W-696, W-697 and W-699 (D-1700 to D-1703, `plans/W-695.md`): fewer reads for a trade, a list of codes and a tax page, and unused code removed. Session B: W-689, W-700 to W-702 (D-1681 to D-1684, #203).
Stage           : The next release, both sessions, is the table in runbook §1. m1.92 is released; dev's four days of §1.81 and the old sales' charges of §1.82 wait for the owner.
Last item commit: "portfolio W-695, W-696, tax W-697: read once what a trade, a list of codes and a tax page read over and over, and remove unused code (W-699) — each query costs its reader 54 ms (D-1700 to D-1703)"
Branch / PR     : B: m1.75. A: m1.101.
Current position: m1.92 (master at c4a8cc4b9) on dev, staging, prod, at Flyway V81, with the same static data on each (runbook §1.92). Session A asks B for its next W-numbers, uses D-1704 – D-1719, runbook §1.94 on, Flyway V82 on; B has its own ranges (W-689, W-700 – W-709, D-1681 – D-1699, runbook §1.85 – §1.89).
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : B: release m1.93 (#203 and m1.101, with runbook §1.85) on the owner's word; A: an item of BACKLOG.md. B merges each green PR and prepares each release, both sessions' (owner, 2026-12-25). 4 to 5 items per PR. W-622c waits, as the owner's broker files hold no futures or options trade (to be ruled). Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # A: m1.101, B: m1.75
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
