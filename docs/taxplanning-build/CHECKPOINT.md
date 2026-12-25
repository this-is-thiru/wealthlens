# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-651, an exchange-traded fund charged as a fund's unit (plans/W-651.md, D-1636), done, session A.
Stage           : On master and not released: W-636 (PR #170), W-540q5 (PR #172). On m1.78, no PR yet: W-651, with V80 and a charges seed (runbook §1.91). m1.73 is released.
Last item commit: "brokercharges W-651: charge an exchange-traded fund as a fund's unit — it bore a share's securities transaction tax (D-1636)"
Branch / PR     : A: m1.78, W-651 pushed, no PR. B: m1.75 (W-637), PR #173.
Current position: m1.73 (master at b0f2e9a7) on dev, staging, prod, at Flyway V79. Session A uses W-654 – W-659, D-1637 on, runbook §1.92 on, Flyway V81 on; B has W-637 – W-649, D-1611 – D-1619, runbook §1.81 – §1.89.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : A: the pull request for m1.78, on the owner's word, then the release of W-636, W-540q5 and W-651; W-622c waits, as the owner's broker files hold no futures or options trade (to be ruled). B: W-637. Waiting on the owner: nine funds' statements (W-652), a CDSL or NSDL statement (W-588, then W-589), W-210 (is any Fyers account on Prime?).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.78
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
