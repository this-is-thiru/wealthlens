# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-586a (opening positions) built and reviewed (D-1425); released with W-586b.
Stage           : W-586a committed on m1.33-runlog. Next: plan W-586b.
Last item commit: "portfolio W-586a: record an opening position — a stated holding on a date, replayed as a credit from its stated acquisition date"
Branch / PR     : m1.33-runlog; no open PR (m1.35 merged as eb827aac).
Current position: m1.35 (v65) on dev, staging, prod. V66 tested in Testcontainers. Next D-row: D-1426. Next W-id: W-596. Runbook precheck §1.59.
Files touched   : none (untracked AGENTS.md and .DS_Store are not ours).
Verification    : Review fixes verified: validate passed; SecurityMovementServiceTest, GiftMovementServiceTest, HoldingReplayTest, ArchitectureTest and WealthLensModulithTest 143/0; SecurityMovementIntegrationTest on OrbStack 18/0 (tests/failures).
Next step       : Plan W-586b (a sale with no holding before it is held, not refused) from the PRD (D-1415): read its row, probe, write the plan, owner approves, Codex builds.
Rules learned   : Opening date controls availability and the stated acquisition date controls FIFO and the buy date. The ordinary sale writer and replay both carry the stated acquisition mode.
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.33-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
