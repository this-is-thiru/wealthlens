# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-586d closed (D-1444); batch 6 complete. Open: W-582 (approval), W-586e e2 – e4 (plans), W-598 – W-601.
Stage           : Stage 6 done for W-586d; pushed to PR #131 (m1.37: W-586c, W-585, W-597, W-596, W-591, W-586e e1, W-586d; V67 – V70).
Last item commit: "taxengine W-586d: cost pre-2018 listed equity at its 31-Jan-2018 value where higher — registered per instrument, per sale, on the split basis"
Branch / PR     : m1.33-runlog; no open PR (PR #130 merged as m1.36, f04407d8).
Current position: m1.36 (v66) on dev, staging, prod; branch holds V67 – V70. Next D-row: D-1445. Next W-id: W-602. Next runbook §1.64; latest Flyway V70.
Files touched   : none (untracked AGENTS.md and .DS_Store are not ours).
Next step       : Check PR #131 is green; owner chooses: release m1.37 (deploy script + §1.60 – §1.63 + register 31-Jan-2018 values), or plan W-586e e2 / W-582.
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
