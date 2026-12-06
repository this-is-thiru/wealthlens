# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : holder release done: m1.23 – m1.25 on dev, staging, prod (v41), runbook §1.26 – §1.32 logged for every database (run log uncommitted on m1.25-runlog); W-507 unblocked.
Stage           : session 149 (2026-12-06): m1.25 deployed everywhere; the owner's prod rebuild OK (W-510); §1.26 – §1.28, §1.30, §1.32 removed from the runbook, §1.31 kept for W-507.
Last item commit: "taxplanning W-511: run a trade again when a login's first trades race to create its own holder — the name index refused the second insert and it answered 500; D-1280"
Branch / PR     : m1.25-runlog (from master a40d9850, PR #116 merged); no PR yet. Worktree ../wealthlens-m1.25 at tag m1.25.
Current position: m1.25 on dev, staging, prod (v41). Next D-row: D-1281. Next W-id: W-512. Runbook §1: §1.31 only (logged everywhere; W-507 removes it).
Next step       : on the owner's word: commit the m1.25 run log and runbook cleanup (docs:), push, PR; then W-507 (remove the one-time move and rebuild, drop account_type and out_sourced_realised_profits_json, profit_and_loss.account_holder_id NOT NULL). Owner deletes the *-pre-m1.2[2-5].dump files.
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength (1,500 now). Integration fixtures name holders via AbstractIntegrationTest.ownHolderId/holderId. OrbStack may be stopped: `orb start` before integration runs (DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock). Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Dumps *-pre-m1.22, *-pre-m1.19 and *-pre-w399 remain in ~/wealthlens-runs (personal data). W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # clean (or only untracked .DS_Store)
git branch --show-current                       # m1.22-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
