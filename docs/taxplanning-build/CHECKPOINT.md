# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-455c2 closed (D-1243). Only W-351 (detailed review, M2) remains in Phase 3.
Stage           : session 147 (2026-12-05): W-455c1 (D-1240), W-324 (D-1241), W-455b2 (D-1242), and W-455c2 (D-1243) built, verified, closed and pushed.
Last item commit: "taxplanning W-455c2: compare TRACES deposited credits against draft taxAtSource and Form No. 130 by employer TAN; D-1243"
Branch / PR     : m1.21-runlog (from master e38cf557); PR #113 open. No other worktrees.
Current position: m1.21 on dev, staging, prod (v32). Next D-row: D-1244. Next W-id: W-464. Runbook §1 has no pending migration.
Next step       : when the owner starts: check PR #113 CI and merge/deploy m1.22, or plan W-351 (detailed review of taxengine, taxplanning, portfolio), or place open proposals (per-tenancy landlord wording from W-456; forecast byEmployer from F12 / W-113a C5a).
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength. OrbStack may be stopped: `orb start` before integration runs (DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock). Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Older dumps *-pre-m1.19 and *-pre-w399 remain in ~/wealthlens-runs (personal data). W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # clean
git branch --show-current                       # m1.21-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
