# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-351c closed (D-1253): S1 – S8, 28 findings placed as W-489 – W-493. Next: W-351d (operations), not yet planned.
Stage           : session 147 (2026-12-05): W-455c1 – W-455c2, W-464, W-465 and the W-464 ci fix closed; m1.22 merged, tagged and run on all three databases.
Last item commit: "taxplanning W-351c: close the tax engine pass, its 28 findings placed as W-489 – W-493 — two wrong figures over tenancies, a loan limit per loan, claim pricing failing on NPS; D-1253"
Branch / PR     : m1.22-runlog (from master 562a1efb); its PR holds the m1.22 run log. No other worktrees.
Current position: m1.22 on dev, staging, prod (v32). Next D-row: D-1254. Next W-id: W-494. Runbook §1 has no pending migration.
Next step       : plan W-351d (W-351 pass d — operations: runbook §0, §2, §3 and the deploy script's queries, on a Testcontainers database, never a real one); stop for the owner's approval.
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
