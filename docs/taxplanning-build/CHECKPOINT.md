# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-586d approved (D-1441); W-599 placed. Next build: W-586d (plans/batch-6-handoff.md item 6).
Stage           : Plan committed; a builder (Codex or Gemini) builds W-586d; Claude reviews.
Last item commit: "docs W-586d: approve the 31-Jan-2018 cost for every pre-2018 equity lot — act chain read, W-599 placed"
Branch / PR     : m1.33-runlog; no open PR (PR #130 merged as m1.36, f04407d8).
Current position: m1.36 (v66) on dev, staging, prod; branch holds V67 – V69. Next D-row: D-1442. Next W-id: W-600. Next runbook §1.63; latest Flyway V69.
Files touched   : none (untracked AGENTS.md and .DS_Store are not ours).
Next step       : Builder builds W-586d; review; plan W-586e e2 when asked; W-582 awaits approval.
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
