# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-596 closed (D-1438). Gemini next: W-591, then W-586e e1 (plans/batch-6-handoff.md).
Stage           : Stage 6 done for W-596; pushed to PR #131 (m1.37: W-586c, W-585, W-597, W-596; V67, V68).
Last item commit: "portfolio W-596: hold a broker row whose symbol is not registered — the rest of the file records and the row releases once its alias is"
Branch / PR     : m1.33-runlog; no open PR (PR #130 merged as m1.36, f04407d8).
Current position: m1.36 (v66) on dev, staging, prod; branch holds V67, V68. Next D-row: D-1439. Next W-id: W-599. Next runbook §1.62; latest Flyway V68.
Files touched   : none (untracked AGENTS.md and .DS_Store are not ours).
Next step       : Review W-591 when Gemini reports; plan W-586d (act-chain search first); W-582 awaits approval.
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
