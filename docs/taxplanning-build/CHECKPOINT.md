# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Session B: W-663 (one search framework, with OR groups; D-1665), W-647 part 1 (the lesser tax on land or a building sold from 23-7-2024, for 2024-25; D-1661), W-660 (charge history searched on the server; D-1662), W-661 (first and last traded day of a holding; D-1663), W-662 (the best and worst stock by name; D-1664). Session A: W-654 (the static data the same on every database; D-1639) and W-646, both done. Everything before them, both sessions', is released.
Stage           : The next release, both sessions, is the table in runbook §1. m1.85 is released; dev's four days of §1.81 and the old sales' charges of §1.82 wait for the owner.
Last item commit: "shared W-663, portfolio, brokercharges: search trades, holdings, exports and charges through one filter framework with OR groups — OR was accepted and ignored, and charges had its own copy (D-1665)"
Branch / PR     : A: m1.86, merged (PR #182). B: m1.75, W-663; PRs #181 and #182 are merged and wait for the release.
Current position: m1.85 (master at 56a6e377) on dev, staging, prod, at Flyway V80, with the same static data on each (runbook §1.92). Session A uses W-655 – W-659, D-1640 on, runbook §1.93 on, Flyway V81 on; B has its own ranges (W-663 – W-669, D-1665 – D-1699, runbook §1.84 – §1.89).
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : B merges each green PR and prepares each release, both sessions' (owner, 2026-12-25): merge W-663, then one release with PR #181's batch on the owner's word. 4 to 5 items per PR. W-622c waits, as the owner's broker files hold no futures or options trade (to be ruled). Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # A: m1.86, B: m1.75
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
