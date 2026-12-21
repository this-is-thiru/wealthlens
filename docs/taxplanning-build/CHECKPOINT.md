# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : m1.40: W-599 (D-1494, D-1502) agy builds; W-600 (D-1501) after it; W-601 research (D-1503) waiting on the owner's R1 – R4 answers. Open: W-599b, W-600b.
Stage           : Stage 4 (build) for W-599 on m1.40.
Last item commit: "docs W-601: plan it as research — find a text on a reshaped lot's 31-Jan-2018 value, then the owner rules among four readings (D-1503)"
Branch / PR     : m1.38 → new PR into master (W-586f onwards); m1.38 itself is deployed (4f3cbee9).
Current position: m1.38 (V70; PR #134, merge 4f3cbee9) on dev, staging, prod since 2026-12-20.38 holds W-586e e2 – e4 (no migration; runbook §1.64, §1.65 before release). Next D-row: D-1504. Next W-id: W-607. Next runbook §1.66; latest Flyway V70.
Files touched   : none of ours (agy's W-599 build is in the working tree, uncommitted; untracked AGENTS.md, .DS_Store are not ours).
Next step       : W-601: the owner answers the download word, the FAQ question and the data check; review W-599 when agy reports.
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
