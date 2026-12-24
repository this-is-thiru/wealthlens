# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-635, the working of the tax cap on older land and buildings (D-1609; m1.72, PR #168, B), and W-540q7, the exchange-list import (D-1630; PR #167, A).
Stage           : On master and not released: W-622a, W-622b, futures and options (D-1607, D-1608; PR #166, B), W-540q7 (PR #167, A), and W-635 (PR #168, B), once merged. No migration, no deploy step; all go with session A's next release.
Last item commit: "taxengine W-635: show the working of the tax cap on older land and buildings — the form's indexed-cost lines were left to the person (D-1609)"
Branch / PR     : session B: m1.72 (PR #168), master merged in. Session A: m1.71 merged (PR #167). One PR per session, the merge asked once when it is green.
Current position: m1.70 (master at a9b54367) on dev, staging, prod, at Flyway V74. Next D-row: D-1631 for session A (B has D-1610 – D-1619). Next W-id: none left for session A (B has W-636 on). Next runbook §1.90 for A (B has §1.81 to §1.89); latest Flyway V74.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Session B: merge PR #168 once green, then the plan for tax year 2024-25 (W-636) on the owner's approval. Session A: rebuild the UI script's jar from master, write and rehearse the release script (W-622a/b, W-540q7, W-635). Then plan W-540q5 (merger pricing); W-622c (futures and options from a broker's file) is session A's module. Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589), W-210 (is any Fyers account on Prime?), whether the older account's gold bond is corrected to bought at issue.
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.72
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
