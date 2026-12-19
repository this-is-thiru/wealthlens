# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Rules: `00-START-HERE.md` §5b.

```
Item            : W-597 closed (D-1437). Gemini next: W-596, then W-591, W-586e e1 (plans/batch-6-handoff.md).
Stage           : Stage 6 done for W-597; pushed to PR #131 (m1.37: W-586c, W-585, W-597).
Last item commit: "taxengine W-597: decide a sale dated only "on or before" from the pack's own dates — refuse naming the date that would decide it"
Branch / PR     : m1.33-runlog; no open PR (PR #130 merged as m1.36, f04407d8).
Current position: m1.36 (v66) on dev, staging, prod; branch holds V67. Next D-row: D-1438. Next W-id: W-599. Next runbook §1.61; latest Flyway V67.
Files touched   : none (untracked AGENTS.md and .DS_Store are not ours).
Next step       : Review W-596 when Gemini reports; plan W-586d (act-chain search for the s.55(2)(ac) IPO offer-for-sale amendment first); W-582 awaits approval.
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
