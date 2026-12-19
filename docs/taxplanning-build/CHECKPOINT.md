# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-586c closed (D-1430). Six plans await approval: W-585, W-582, W-597, W-596, W-591, W-586e.
Stage           : Stage 6 done for W-586c; m1.37 (V67) not released. W-586d not planned (2018 grandfathering in no pack; Gazette reads needed).
Last item commit: "portfolio W-586c: mark what each lot and sale rests on — an unknown cost shows no gain and the tax year refuses it"
Branch / PR     : m1.33-runlog; no open PR (PR #130 merged as m1.36, f04407d8).
Current position: m1.36 (v66) on dev, staging, prod; branch holds V67. Next D-row: D-1431. Next W-id: W-599. Next runbook §1.61; latest Flyway V67.
Files touched   : none (untracked AGENTS.md and .DS_Store are not ours).
Next step       : Owner approves the six plans (each a D-row) and says whether to push m1.33-runlog; the builder takes the next approved plan.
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
