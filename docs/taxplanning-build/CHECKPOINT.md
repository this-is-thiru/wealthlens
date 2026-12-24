# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-540q12, a gold bond allotted at issue (D-1628), after W-540q11 (D-1627), both on m1.70; V74, runbook §1.79.
Stage           : On master and not released: W-540q11, W-540q12 (PR #165, A), W-634 (PR #163, B), and W-622a, W-622b, futures and options (D-1607, D-1608; PR #166, B, no deploy step), once merged. All go with session A's next release.
Last item commit: "taxengine W-635: show the working of the tax cap on older land and buildings — the form's indexed-cost lines were left to the person (D-1609)"
Branch / PR     : session B: m1.68 off master at a9b54367. One PR per session, the merge asked once when it is green.
Current position: m1.66 (master at 5b68f966) on dev, staging, prod, at Flyway V73. Next D-row: D-1629 for session A (B has D-1610 – D-1619). Next W-id: none left for session A (B has W-636 on). Next runbook §1.90 for A (B has §1.81 to §1.89); latest Flyway V74, on no database yet.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Session B: W-635 (D-1609) is on m1.72, its pull request and merge on the owner's word; then the next item from BACKLOG.md. Session A: the release (§1.79 needs the owner's bond and its day). W-540q7 and W-540q5 are open. Waiting on the owner: a CDSL or NSDL statement (W-588, then W-589), W-210 (is any Fyers account on Prime?).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.68
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
