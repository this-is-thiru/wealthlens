# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-505b + W-506 committed (D-1277, V41, runbook §1.32); the holder work W-485 – W-505b is complete; W-507 (WL-52) waits for the release's run log.
Stage           : session 149 (2026-12-06): W-505b pipeline 47604445433 success; holder release m1.23 checklist prepared (deploy-m1.23.sh, holders-m1.23.sh in ~/wealthlens-runs, rehearsed OK on a scratch database); runbook §1.30 step 3 fixed (read holds_portfolio, which V41 drops).
Last item commit: "taxplanning W-505b, W-506: drop the account type and key imported rows by holder id — the type decided tax and grouping beside the holder, and a rename made an imported file new; V41; runbook §1.32; D-1277"
Branch / PR     : m1.22-runlog (from master 562a1efb); its PR (#114) holds the m1.22 run log. No other worktrees.
Current position: m1.22 on dev, staging, prod (v32; V33 ready in m1.22-runlog). Next D-row: D-1278. Next W-id: W-508. Runbook §1: §1.26 pending (W-466, read-only, before and after the next release); §1.27 pending (W-501, read-only, after the next release); §1.28 pending (W-482, read-only, after the next release); §1.30 pending (W-502a + W-502b, replacing W-485's §1.29: count and precheck before, check, merge and name holders right after the next release). §1.31 pending (W-505a, after §1.30); §1.32 pending (W-505b + W-506, read-only, before and after).
Next step       : release m1.23 by its checklist, row by row on the owner's pasted output: commit the runbook fix, merge PR #114, tag m1.23, build the jar in ../wealthlens-m1.23, then dev, staging, prod: deploy-m1.23.sh, then holders-m1.23.sh, then run-log rows. Point before it: 610b6a4d.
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
