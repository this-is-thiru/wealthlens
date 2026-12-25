# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Session A: W-678 (D-1653), the portfolio's classes by topic, on W-677 (D-1652, #193). W-675 to W-678 wait for the next release; everything before them, both sessions', is released with m1.88.
Stage           : The next release, both sessions, is the table in runbook §1. m1.88 is released; dev's four days of §1.81 and the old sales' charges of §1.82 wait for the owner.
Last item commit: "portfolio W-678: sort the portfolio module into folders by topic — one folder per layer held 336 classes (D-1653)"
Branch / PR     : A: m1.94, W-678. B: none open (#192 merged).
Current position: m1.88 (master at 54c663006) on dev, staging, prod, at Flyway V80, with the same static data on each (runbook §1.92). Session A uses W-670 – W-679, D-1645 – D-1659, runbook §1.93 on, Flyway V81 on; B has its own ranges (W-680 – W-689, D-1672 – D-1699, runbook §1.85 – §1.89).
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : A: the `identity` module, step 3 of D-1650, once W-678 is merged. B merges each green PR and prepares each release, both sessions' (owner, 2026-12-25): B starts no batch in main code while A moves modules. 4 to 5 items per PR. W-622c waits, as the owner's broker files hold no futures or options trade (to be ruled). Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # A: m1.94, B: m1.75
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
