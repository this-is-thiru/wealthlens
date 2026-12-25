# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Session B: W-703 to W-707 (D-1685 to D-1689, `plans/W-703.md`): what the front end had to work around. Session A: no open branch; W-710 on.
Stage           : The next release, both sessions, is the table in runbook §1. m1.93 is released; dev's four days of §1.81 and the old sales' charges of §1.82 wait for the owner.
Last item commit: "identity W-703, portfolio W-704, W-705, W-707, tax W-706: tell a front end what it had to work around — the server held each fact and did not say it (D-1685 to D-1689)"
Branch / PR     : B: m1.75. A: none.
Current position: m1.93 (master at fccaecc81) on dev, staging, prod, at Flyway V81, with the same static data on each (runbook §1.92). Session A asks B for its next W-numbers, uses D-1704 – D-1719, runbook §1.94 on, Flyway V82 on; B has its own ranges (W-689, W-700 – W-709, D-1681 – D-1699, runbook §1.85 – §1.89).
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : B: merge W-703 to W-707, then release m1.94 on the owner's word; A: an item of BACKLOG.md. B merges each green PR and prepares each release, both sessions' (owner, 2026-12-25). 4 to 5 items per PR. W-622c waits, as the owner's broker files hold no futures or options trade (to be ruled). Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589).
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
