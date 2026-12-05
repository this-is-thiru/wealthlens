# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-458 DONE (D-1236). m1.21 deployed (D-1235).
Stage           : session 146 (2026-12-05): W-457 closed, m1.21 deployed, W-458 planned (Revision 1), built, closed.
Last item commit: "taxplanning W-458: count the tax an employer pays on non-monetary perquisites as deducted, not taken from pay — perquisiteValueCovered, the employer's average rate, coverage → W-459; D-1236"
Branch / PR     : m1.21-runlog (from master e38cf557); PR #113 open. No other worktrees (m1.19, m1.20, m1.21, w455 removed 2026-12-05).
Current position: m1.21 on dev, staging, prod (v32). Next D-row: D-1237. Next W-id: W-462. Runbook §1 has no pending migration.
Next step       : Owner's "next" (W-459 in BACKLOG order). Open proposals to place: per-tenancy landlord wording (W-456); forecast byEmployer from F12 (W-113a C5a).
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength. OrbStack may be stopped: `orb start` before integration runs. Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Older dumps *-pre-m1.19 and *-pre-w399 remain in ~/wealthlens-runs (personal data). W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # clean
git branch --show-current                       # m1.21-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.