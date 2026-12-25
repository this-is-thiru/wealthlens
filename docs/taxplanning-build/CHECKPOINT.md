# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Session B: W-663 (one search framework, with OR groups; D-1665), W-647 part 1 (the lesser tax on land or a building sold from 23-7-2024, for 2024-25; D-1661), W-660 (charge history searched on the server; D-1662), W-661 (first and last traded day of a holding; D-1663), W-662 (the best and worst stock by name; D-1664). Session A: W-655 (correct a recorded company event; D-1640), W-656 (refuse deleting one in use; D-1641), W-657 (the static data tool writes events; D-1642), W-654 (the static data the same on every database; D-1639) and W-646, all done. Everything before them, both sessions', is released.
Stage           : The next release, both sessions, is the table in runbook §1. m1.85 is released; dev's four days of §1.81 and the old sales' charges of §1.82 wait for the owner.
Last item commit: "corporate W-655, W-656, docs W-657: correct a recorded company event, refuse deleting one in use, and write what a database lacks of them — a wrong event could only be fixed by SQL (D-1640 to D-1642)"
Branch / PR     : A: m1.87, W-655 to W-657 (PR #184). B: m1.75, W-663, merged (PR #183). PRs #181 to #184 make one release.
Current position: m1.85 (master at 56a6e377) on dev, staging, prod, at Flyway V80, with the same static data on each (runbook §1.92). Session A uses W-658 – W-659, D-1643 on, runbook §1.93 on, Flyway V81 on; B has its own ranges (W-663 – W-669, D-1665 – D-1699, runbook §1.84 – §1.89).
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : B merges each green PR and prepares each release, both sessions' (owner, 2026-12-25): merge PR #184, then one release of #181 to #184 on the owner's word. 4 to 5 items per PR. W-622c waits, as the owner's broker files hold no futures or options trade (to be ruled). Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # A: m1.87, B: m1.75
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
