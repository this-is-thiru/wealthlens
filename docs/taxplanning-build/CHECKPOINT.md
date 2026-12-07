# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-512, W-515, W-517, W-518, W-520 (one batch): runbook §1.33 – §1.37 removed; RunbookStatementsIntegrationTest asks for each PSQL form (C1b).
Stage           : session 152 (2026-12-07): built and verified, uncommitted; awaiting the owner's word.
Last item commit: "taxplanning W-512, W-515, W-517, W-518, W-520: remove runbook §1.33 – §1.37 and ask the runbook test for each form of PSQL call — m1.26's checks were logged OK on every database, and a count of blocks fell with each removal; D-1297"
Branch / PR     : m1.26-runlog (from master 66669eaa; run log a7efd33b), no PR yet. Worktree ../wealthlens-m1.26 at tag m1.26.
Current position: m1.26 on dev, staging, prod (v43). Next D-row: D-1298. Next W-id: W-521. Runbook §1: only §1.3, §1.5, §1.11 (the owner's registers); next number §1.38.
Next step       : on "commit and push": commit the batch's paths, push, republish WL-A-2 and read it back; then open the PR for m1.26-runlog only if the owner asks; next item from BACKLOG.
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength (1,500 now). Integration fixtures name holders via AbstractIntegrationTest.ownHolderId/holderId. OrbStack may be stopped: `orb start` before integration runs (DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock). Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Dumps *-pre-m1.22, *-pre-m1.19 and *-pre-w399 remain in ~/wealthlens-runs (personal data). W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # clean (or only untracked .DS_Store)
git branch --show-current                       # m1.26-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.