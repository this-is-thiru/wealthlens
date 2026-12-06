# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-488 committed and pushed (PR #117): jobs' dead letter deduplicated, exposed to owner (GET/DELETE), and erased with subjects & logs.
Stage           : session 150 (2026-12-06): stage 6, committed and pushed (incl. api-collection); plan steps 1 – 6 ticked.
Last item commit: "taxplanning W-488: deduplicate open job failures, expose GET/DELETE /api/v1/admin/tax/jobs/failures, and erase with subjects and log retention; D-1285"
Branch / PR     : m1.25-runlog, PR #117 open (W-487 run 47627940298 green; W-488 pushed). Worktree ../wealthlens-m1.25 at tag m1.25.
Current position: m1.25 on dev, staging, prod (v41); PR #117 carries W-507 (V42, not released), W-503, W-486, W-487 and W-488. Next D-row: D-1286. Next W-id: W-515. Runbook §1: §1.33 only.
Next step       : check PR #117's pipeline for W-488; then W-490 (Phase 1, next in order).
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength (1,500 now). Integration fixtures name holders via AbstractIntegrationTest.ownHolderId/holderId. OrbStack may be stopped: `orb start` before integration runs (DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock). Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Dumps *-pre-m1.22, *-pre-m1.19 and *-pre-w399 remain in ~/wealthlens-runs (personal data). W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # clean (or only untracked .DS_Store)
git branch --show-current                       # m1.25-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
