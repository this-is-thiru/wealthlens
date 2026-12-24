# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-636, capital gains for 2024-25 (plans/W-636.md, D-1610), done, session B on m1.74. W-650 (session A, ten parts) is merged, PR #169.
Stage           : Not released, on master: W-622a, W-622b (PR #166), W-540q7 (PR #167), W-635 (PR #168), W-650 (PR #169); W-636 follows on its own PR.
Last item commit: "taxengine W-636: work out each 2024-25 sale's gain and term — the capital gains page refused the year (D-1610)"
Branch / PR     : B: m1.74 from master at b0f2e9a7c, its PR waits for the owner's word to merge. A: m1.73 merged.
Current position: m1.70 (master at a9b54367) on dev, staging, prod, at Flyway V74. Session A uses W-650 – W-659, D-1634 on, runbook §1.90 on, Flyway V75 on; B has W-637 – W-649, D-1611 – D-1619, runbook §1.81 – §1.89.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : B: merge W-636's PR on the owner's word, then plan W-637. A: build the release jar from master, hand `ui-changes-W-650.md` to the UI session, then the owner runs the release on dev, staging and prod. Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589), W-210 (is any Fyers account on Prime?).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.74
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
