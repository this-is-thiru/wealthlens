# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : m1.22 released (D-1248): RESULT OK on dev, staging, prod; run log committed and pushed, WL-A-2 published.
Stage           : session 147 (2026-12-05): W-455c1 – W-455c2, W-464, W-465 and the W-464 ci fix closed; m1.22 merged, tagged and run on all three databases.
Last item commit: "taxplanning W-465: take the forecast's byEmployer from the employer's projection where each employer year is entered and the part is stated; D-1246"
Branch / PR     : m1.22-runlog (from master 562a1efb); its PR holds the m1.22 run log. No other worktrees.
Current position: m1.22 on dev, staging, prod (v32). Next D-row: D-1249. Next W-id: W-466. Runbook §1 has no pending migration.
Next step       : plan W-351 (detailed review of taxengine, taxplanning, portfolio) when the owner starts.
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength. OrbStack may be stopped: `orb start` before integration runs (DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock). Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Dumps *-pre-m1.22, *-pre-m1.19 and *-pre-w399 remain in ~/wealthlens-runs (personal data). W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # clean
git branch --show-current                       # m1.22-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
