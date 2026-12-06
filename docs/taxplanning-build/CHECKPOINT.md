# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-508 committed (D-1278) with the m1.23 run log (dev, staging OK; prod CHECK, open: the owner's login waits for m1.24).
Stage           : session 149 (2026-12-06): m1.23 (1675fdba, tag m1.23) on dev, staging, prod (v41); prod §1.31 refused the owner's login by one paisa; W-508 built.
Last item commit: "taxplanning W-508: rebuild each profit-and-loss figure as its sales' exact sum, rounded once — rounding after every sale drifted a paisa and refused the owner's prod years; m1.23 run log; D-1278"
Branch / PR     : m1.23-runlog (from master 1675fdba, PR #114 merged); its PR holds W-508 and the m1.23 run log. Worktree ../wealthlens-m1.23 at tag m1.23.
Current position: m1.23 on dev, staging, prod (v41). Next D-row: D-1279. Next W-id: W-510. Runbook §1: §1.26 pending (W-466, read-only, before and after the next release); §1.27 pending (W-501, read-only, after the next release); §1.28 pending (W-482, read-only, after the next release); §1.30 pending (W-502a + W-502b, replacing W-485's §1.29: count and precheck before, check, merge and name holders right after the next release). §1.31 pending (W-505a, after §1.30); §1.32 pending (W-505b + W-506, read-only, before and after).
Next step       : pipeline green → merge, tag m1.24 (no migration), build ../wealthlens-m1.24; owner runs deploy-m1.24.sh dev, staging, prod, then holders-m1.24.sh prod; log the runs; then W-507.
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
