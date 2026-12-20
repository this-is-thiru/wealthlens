# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-586f built; benchmark token fixed, benchmark running on PR #135 (RUN_BENCHMARKS on). W-586g g1 approved (D-1468); agy builds from plans/batch-15-handoff.md. Open: W-582 (approval), W-598 – W-601.
Stage           : W-586f benchmark on the pipeline; W-586g g1 build (agy). RUN_BENCHMARKS is ON: delete it once the benchmark job is read.
Last item commit: "test W-586f: sign the benchmark's token with the app's HS256 key, and plan W-586g g1 — the coverage timeline names the held sales each gap blocks (D-1468)"
Branch / PR     : m1.38 → new PR into master (W-586f onwards); m1.38 itself is deployed (4f3cbee9).
Current position: m1.38 (V70; PR #134, merge 4f3cbee9) on dev, staging, prod since 2026-12-20.38 holds W-586e e2 – e4 (no migration; runbook §1.64, §1.65 before release). Next D-row: D-1469. Next W-id: W-604. Next runbook §1.66; latest Flyway V70.
Files touched   : none (untracked AGENTS.md, .DS_Store are not ours).
Next step       : Read PR #135's benchmark job (200 rebuilds, max 1 per holding); gh variable delete RUN_BENCHMARKS; close W-586f (next free D-row). Review W-586g g1 when agy reports.
Rules learned   : Before staging or batching trade-path writes, map every write to one step from the code (8 revision rounds in e2/e3a). Test-only fixes are the builder's, reported (D-1454). Guard a check by locking what it reads, never by listing writers (D-1458). A change to lock order runs every *ConcurrencyIntegrationTest (D-1463).
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596. m1.38 on dev: §1.64 lists three gaps in one Fyers holder's test uploads; left as they are.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.38
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
