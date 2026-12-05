# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-455b2 closed (D-1242). W-455c2 APPROVED and now unblocked.
Stage           : session 147 (2026-12-05): W-455c1 (D-1240), W-324 (D-1241), and W-455b2 (D-1242) built, verified, closed and pushed.
Last item commit: "taxplanning W-455b2: parse TRACES Annual Tax Statement (UTF-8 ^-delimited Text) into confirmed readings; D-1242"
Branch / PR     : m1.21-runlog (from master e38cf557); PR #113 open. No other worktrees.
Current position: m1.21 on dev, staging, prod (v32). Next D-row: D-1243. Next W-id: W-464. Runbook §1 has no pending migration.
Next step       : build W-455c2 (approved in plans/W-455c.md C4a, C5a): read 2025 s.390(5) and Rules 2026 credit rule first (stop and ask if open), add TRACES section-code legend to TRACES_STATEMENT.json (relock), and add credit lines to DepartmentFigures. Open proposals to place: per-tenancy landlord wording (W-456); forecast byEmployer from F12 (W-113a C5a).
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
