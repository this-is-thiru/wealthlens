# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Session B: W-642 (three of six funds' shares for 2024-25), W-643 (a sale without its charges by code is listed, the year shows), W-644 (those charges entered by code), W-645 (the lesser of two taxes on a listed share sold before 23-7-2024; D-1618, D-1619), W-648 and W-649 (totals of the charge history and of the trades from the server; D-1660). Everything before them, both sessions', is released.
Stage           : The next release, both sessions, is the table in runbook §1. m1.83 is released; dev's four days of §1.81 wait for the owner.
Last item commit: "brokercharges W-648, portfolio W-649: answer the totals of the charge history and of the trades — the pages downloaded every row to add them up (D-1660)"
Branch / PR     : A: m1.82, merged (PR #177). B: m1.75, one pull request with W-642 to W-645, W-648, W-649 and the records of the m1.83 release.
Current position: m1.83 (master at 46815836) on dev, staging, prod, at Flyway V80. Session A uses W-654 – W-659, D-1638 on, runbook §1.92 on, Flyway V81 on; B has W-661 – W-669, D-1661 – D-1699, runbook §1.84 – §1.89.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : B merges each green PR and prepares each release, both sessions' (owner, 2026-12-25): merge this batch, then its release. 4 to 5 items per PR. W-622c waits, as the owner's broker files hold no futures or options trade (to be ruled). Waiting on the owner: nine funds' statements (W-652), a CDSL or NSDL statement (W-588, then W-589), W-210 (is any Fyers account on Prime?).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # A: m1.82, B: m1.75
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
