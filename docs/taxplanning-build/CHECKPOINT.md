# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Session B: W-637 and W-640 (gains for 2023-24, the indexed cost before 23-7-2024; D-1611, D-1612), W-638 (a listed gold or silver fund's unit, D-1613), W-609 (a gift of ESOP shares before 1-4-2025, D-1614), done, merged (PR #173). Session A: W-651 (D-1636) and W-653 (D-1637), done, merged (PRs #174, #175) and released.
Stage           : The next release, both sessions, is the table in runbook §1: PR #173's four, which need nothing on a database. m1.79 is released.
Last item commit: "taxengine W-638, W-609: give a listed non-equity fund unit twelve months, refuse a pre-2025 ESOP gift — one sale stopped the year, the gift went unsaid (D-1613, D-1614)"
Branch / PR     : A: m1.81, the records of the m1.79 release. B: m1.75, merged.
Current position: m1.79 (master at e72c8298) on dev, staging, prod, at Flyway V80. Session A uses W-654 – W-659, D-1638 on, runbook §1.92 on, Flyway V81 on; B has W-642 – W-649, D-1615 – D-1619, runbook §1.81 – §1.89.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : B merges each green PR and prepares each release, both sessions' (owner, 2026-12-25): the m1.79 records, then the release of the runbook §1 table. 4 to 5 items per PR. W-622c waits, as the owner's broker files hold no futures or options trade (to be ruled). Waiting on the owner: nine funds' statements (W-652), a CDSL or NSDL statement (W-588, then W-589), W-210 (is any Fyers account on Prime?).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # A: m1.81, B: m1.75
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
