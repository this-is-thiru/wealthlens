# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Session A: W-675 (D-1650), step 1 of the three modules, and W-676 (D-1651), one Maven module at the root. Session B: W-666 to W-669 (D-1668 to D-1671), merged. W-666 to W-674 wait for the release m1.88; everything before them is released with m1.87.
Stage           : The next release, both sessions, is the table in runbook §1. m1.87 is released; dev's four days of §1.81 and the old sales' charges of §1.82 wait for the owner.
Last item commit: "build W-676: make the repository one Maven module at its root — the backend folder and second pom were left from several modules (D-1651)"
Branch / PR     : A: m1.91, W-675 (PR #190); m1.92, W-676. B: m1.75, merged (PR #189).
Current position: m1.87 (master at 6bbffcf95) on dev, staging, prod, at Flyway V80, with the same static data on each (runbook §1.92). Session A uses W-670 – W-679, D-1645 – D-1659, runbook §1.93 on, Flyway V81 on; B has its own ranges (D-1672 – D-1699, runbook §1.85 – §1.89; its work items are used up).
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : A: the next step of `plans/W-675.md` once W-676 is merged. B merges each green PR and prepares each release, both sessions' (owner, 2026-12-25): the next release carries runbook §1.84 and waits for the owner's yes. 4 to 5 items per PR. W-622c waits, as the owner's broker files hold no futures or options trade (to be ruled). Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # A: m1.92, B: m1.75
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
