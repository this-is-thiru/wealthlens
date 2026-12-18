# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-586a (D-1427) and W-586b (D-1428) closed; m1.36 on every database. Next: W-586c (every figure says what it rests on).
Stage           : Close-out committed; runbook republished to WL-A-2.
Last item commit: "docs W-586a W-586b: close m1.36 — openings and held short sales on every database; §1.59 removed"
Branch / PR     : m1.33-runlog; no open PR (PR #130 merged as m1.36, f04407d8).
Current position: m1.36 (v66) on dev, staging, prod. Next D-row: D-1429. Next W-id: W-597. Next runbook §1.60; latest Flyway V66.
Files touched   : none (untracked AGENTS.md and .DS_Store are not ours).
Next step       : Plan W-586c (lots, sale rows and P&L carry COMPLETE / STATED_OPENING / UNKNOWN_COST; unknown-cost openings from D-1425 C2) from the PRD (D-1415): read its row, probe, write the plan, owner approves, Codex builds.
Rules learned   : A new Flyway migration must be appended to FlywaySchemaBaselineIntegrationTest's list (PR #130 gate). Coordinator plans & reviews; Codex builds and stops before commit; the PR gate job is the failure signal.
Flags for owner : Dev: one old-order BAJAJ-AUTO pair waits until the owner deletes that user's data; correct nothing there. Wanted: the JPL credit date, before that file is imported. Old-symbol intake is W-596.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.33-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
