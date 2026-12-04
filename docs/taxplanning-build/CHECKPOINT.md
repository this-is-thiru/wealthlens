# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-226 DONE (D-1216), committed and pushed to PR #112.
Stage           : session 144 (2026-12-04) opened PR #112, planned, built and closed W-226; runbook §1.24 published to WL-A-2.
Last item commit: "taxplanning W-226: cost a land sale received by gift, will or inheritance at its previous owner's cost, charges and improvements, held from their date; D-1216"
Branch / PR     : m1.20-runlog, PR #112 (open; check its run for W-226, don't wait). api-collection main carries "Record an Inherited Property Sale".
Current position: m1.20 on dev, staging, prod (v26). Next D-row: D-1217. Next W-id: W-454 (W-453 placed by W-226 C6). V27–V31 pending deploy (runbook §1.20–§1.24).
Next step       : Owner names the next item (every open row is gated or waits on a condition); check PR #112's gate on the pack-review fix.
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
