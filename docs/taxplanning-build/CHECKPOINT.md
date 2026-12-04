# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-454d DONE (D-1229, committed and closed). W-454 (F12) complete but W-456, placed by it (house rent and house-property interest after the cut-off).
Stage           : session 145 (2026-12-04) closed W-453a – c, W-454a, W-454b1, W-454b2, W-454c, W-454d; split W-454b (D-1223). Beside it, in worktree `wealthlens-w455`: W-455 split, W-455a and W-455a2 closed (D-1226, D-1228); next W-455b (the AIS PDF parser), then W-455b2.
Last item commit: "taxplanning W-454d: count a Chapter VIII or leave-travel claim after the employer's cut-off only as far as it is evidenced, the claims per year as r.205(2) rule data, and project what the unproved part costs; W-456 placed; D-1229"
Branch / PR     : m1.20-runlog, PR #112 (open; W-454d pushed, gate to check). api-collection main carries the W-454d docs.
Current position: m1.20 on dev, staging, prod (v26). Next D-row: D-1230. Next W-id: W-457. V27–V32 pending deploy (runbook §1.20–§1.25).
Next step       : Check PR #112's gate on the W-454d commit; then wait for the owner ("take W-456" / "next").
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength. OrbStack may be stopped: `orb start` before integration runs. Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). V14-before-m1.10 cause unrecorded. Delete *-pre-w428c / *-pre-m1.20 dumps & .env.pre-w428c. W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # clean
git branch --show-current                       # m1.20-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
