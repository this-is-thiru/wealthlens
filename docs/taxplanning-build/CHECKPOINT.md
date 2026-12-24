# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-650, one instrument record (plans/W-650.md, D-1631), nine parts on m1.73. Built: W-650a, W-650b, W-650c, W-650d, W-650e, W-650f, W-650g, W-650h, W-650i.
Stage           : Not released: W-622a, W-622b (PR #166) and W-540q7 (PR #167), on master; W-650 goes with them in one release.
Last item commit: "portfolio W-650i: refuse a build that reads or stores what a stock is outside the instrument — six classes and tables had their own copy (D-1631)"
Branch / PR     : m1.73, from master at b2aadaef; one PR for all nine parts, opened when they are built. Session B holds m1.72 (PR #168, W-635) and m1.74 on.
Current position: m1.70 (master at a9b54367) on dev, staging, prod, at Flyway V74. Session A uses W-650 – W-659, D-1632 on, runbook §1.90 on, Flyway V75 on; B has W-636 – W-649, D-1610 – D-1619, runbook §1.81 – §1.89.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Register the 2025-26 holdings shares of the funds and exchange-traded funds held or sold, from the fund houses' monthly portfolios; rehearse the release script twice on copies of the three databases; hand `ui-changes-W-650.md` to the UI session. Waiting on the owner: the merge, a CDSL or NSDL statement (W-588, then W-589), W-210 (is any Fyers account on Prime?).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.73
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
