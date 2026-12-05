# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : m1.21 deployed on dev, staging, prod (D-1235). W-457 DONE (D-1234).
Stage           : session 146 (2026-12-05): W-457 closed; PR #112 merged (e38cf557), tagged m1.21, deployed on dev, staging, prod.
Last item commit: "taxplanning W-457: read s.392 and 1961 s.192 / s.192A whole and place what is not modelled — W-458 – W-461; D-1234"
Branch / PR     : m1.21-runlog (from master e38cf557); PR #112 merged. Worktrees wealthlens-m1.19, -m1.20, -w455 stale; remove when the owner says.
Current position: m1.21 on dev, staging, prod (v32). Next D-row: D-1236. Next W-id: W-462. Runbook §1 has no pending migration.
Next step       : Owner's "next" (W-458 in BACKLOG order). Open proposals to place: per-tenancy landlord wording (W-456); forecast byEmployer from F12 (W-113a C5a).
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength. OrbStack may be stopped: `orb start` before integration runs. Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Delete *-pre-m1.20 and *-pre-m1.21 dumps once you are satisfied (runbook: personal data). W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # clean
git branch --show-current                       # m1.21-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.