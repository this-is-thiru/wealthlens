# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : m1.40 (PR #136) complete: W-599 (D-1505), W-601 ruling (d) (D-1506), W-600 (D-1508); ready to merge and deploy (V72, runbook §1.67). Open: W-599b, W-600b, W-600c, W-601b, W-607.
Stage           : Release: m1.40 waits on the owner's merge of PR #136.
Last item commit: "docs W-600: close the business-trust units — both tiers passed with the registry and the transfer-STT rows (D-1508)"
Branch / PR     : m1.38 → new PR into master (W-586f onwards); m1.38 itself is deployed (4f3cbee9).
Current position: m1.38 (V70; PR #134, merge 4f3cbee9) on dev, staging, prod since 2026-12-20.38 holds W-586e e2 – e4 (no migration; runbook §1.64, §1.65 before release). Next D-row: D-1509. Next W-id: W-607. Next runbook §1.66; latest Flyway V70.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : After the owner merges PR #136: build the jar from the merge commit and write ~/wealthlens-runs/deploy-m1.40.sh (V71 → V72, §1.67).
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463). A plan names every delete by table and method, leaves no point a read can settle, and refolds only the rows the original writer wrote (W-586g g3).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.38
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
