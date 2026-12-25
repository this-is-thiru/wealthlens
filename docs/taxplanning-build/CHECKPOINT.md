# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Session A: W-658 (libraries and poms; D-1643) and W-659 (a certificate heading keeps to its column; D-1644), done. Everything before them, both sessions', is released with m1.86: session B's W-647 part 1 and W-660 to W-663 (D-1661 to D-1665), session A's W-655 to W-657 (D-1640 to D-1642).
Stage           : The next release, both sessions, is the table in runbook §1. m1.86 is released; dev's four days of §1.81 and the old sales' charges of §1.82 wait for the owner.
Last item commit: "build W-658, taxplanning W-659: update every library, trim the poms, and keep a certificate heading to its own column — 41 known advisories, and the new PDF library showed the reader taking a neighbour's word (D-1643, D-1644)"
Branch / PR     : A: m1.88, W-658 and W-659. B: m1.75, merged (PR #183), with the release records of m1.86 on it, to ride with B's next PR.
Current position: m1.86 (master at b631a682) on dev, staging, prod, at Flyway V80, with the same static data on each (runbook §1.92). Session A uses W-670 – W-679, D-1645 – D-1659, runbook §1.93 on, Flyway V81 on; B has its own ranges (W-664 – W-669, D-1666 – D-1699, runbook §1.84 – §1.89).
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : B merges each green PR and prepares each release, both sessions' (owner, 2026-12-25): B's next batch waits for the owner's yes. 4 to 5 items per PR. W-622c waits, as the owner's broker files hold no futures or options trade (to be ruled). Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # A: m1.88, B: m1.75
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
