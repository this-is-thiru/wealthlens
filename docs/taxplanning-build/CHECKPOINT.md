# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-453b DONE (D-1219, committed and closed). Next open: W-453c (D-1217).
Stage           : session 145 (2026-12-04) closed W-453a; planned, built and closed W-453b.
Last item commit: "taxplanning W-453b: cost a land sale whose value was taxed as its seller's income on receipt at the value taken into account then; D-1219"
Branch / PR     : m1.20-runlog, PR #112 (open; W-453b pushed, gate to check). api-collection main carries "Record a Property Sale Bought Below Its Stamp Duty Value".
Current position: m1.20 on dev, staging, prod (v26). Next D-row: D-1220. Next W-id: W-454. V27–V32 pending deploy (runbook §1.20–§1.25).
Next step       : Check PR #112's gate on the W-453b commit; then wait for the owner ("next").
Housekeeping    : Release worktrees wealthlens-m1.19 and wealthlens-m1.20 on disk; delete ~/wealthlens-runs/*-pre-m1.20.dump once verified.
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
