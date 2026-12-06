# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-510 committed (D-1279) with the m1.24 run log (prod §1.31 for the owner's login open until m1.25).
Stage           : session 149 (2026-12-06): m1.24 on dev, staging, prod (v41); its rebuild refused the owner's login on live-fold rounding (7 figures, 1 – 2 paise); W-510 built.
Last item commit: "taxplanning W-510: keep a one-holder year's profit-and-loss row as stored, naming its holder — the live fold's rounding made no sum match the owner's prod rows to the paisa; m1.24 run log; D-1279"
Branch / PR     : m1.24-runlog (from master 07d55e35); its PR holds W-510 and the m1.24 run log. Worktrees ../wealthlens-m1.23, ../wealthlens-m1.24.
Current position: m1.24 on dev, staging, prod (v41). Next D-row: D-1280. Next W-id: W-511. Runbook §1: §1.26 pending (W-466, read-only, before and after the next release); §1.27 pending (W-501, read-only, after the next release); §1.28 pending (W-482, read-only, after the next release); §1.30 pending (W-502a + W-502b, replacing W-485's §1.29: count and precheck before, check, merge and name holders right after the next release). §1.31 pending (W-505a, after §1.30); §1.32 pending (W-505b + W-506, read-only, before and after).
Next step       : pipeline green → merge, tag m1.25 (no migration), build ../wealthlens-m1.25; owner runs deploy-m1.25.sh dev, staging, prod, then holders-m1.25.sh prod; log; then W-507.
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
