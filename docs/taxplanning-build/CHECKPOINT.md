# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : Session B: W-740 to W-744 merged (D-1720 to D-1724, `plans/W-740.md`). Session A: W-719 and W-730 to W-733 (V82), W-734 to W-739 and W-760 to W-762 merged (V83); W-763 to W-767 merged; W-768 to W-772 (`m1.108`).
Stage           : The next release, both sessions, is the table in runbook §1. m1.97 is released; dev's four days of §1.81 and the old sales' charges of §1.82 wait for the owner.
Last item commit: "charges W-768 to W-772: say what was traded, name each stock, show the charge typed, compare brokers, and never change a demat account by adding it again — the charges page asks it (D-1746, D-1747)"
Branch / PR     : B: m1.75. A: m1.108.
Current position: m1.97 (5b4948dac) on dev, staging, prod, at Flyway V83, with the same static data on each (runbook §1.92). Session A uses W-760 – W-779, D-1740 – D-1759, runbook §1.95 on, Flyway V84 on; B has its own ranges (W-689, W-700 – W-709, W-720 – W-729, W-745 – W-759, D-1681 – D-1699, D-1725 – D-1739, runbook §1.85 – §1.89).
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : A: read the probes of `m1.108` (runs 51891915947 and 51891928794), fix what they show, tick the plan's last step, open the PR. B: merge A's `m1.108` PR when green; propose B's next batch to the owner (W-745 on). B merges each green PR and prepares each release, both sessions' (owner, 2026-12-25). 4 to 5 items per PR. W-622c waits, as the owner's broker files hold no futures or options trade (to be ruled). Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # A: m1.108, B: m1.75
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
