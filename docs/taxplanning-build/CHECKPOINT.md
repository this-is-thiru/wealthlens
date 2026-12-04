# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-454b1 DONE (D-1224, committed and closed). Next open: W-454b2 (F12.2b, Form No. 122 particulars and the s.392(4)(b) floor as rule data, with a relock).
Stage           : session 145 (2026-12-04) closed W-453a – c; placed F12 as W-454 (D-1221) and W-455; closed W-454a; split W-454b (D-1223); built and closed W-454b1.
Last item commit: "taxplanning W-454b1: estimate the year's tax one employer should deduct toward on a given day, from its own salary as it then knew it — the employer's view of F12; W-454b split (D-1223); D-1224"
Branch / PR     : m1.20-runlog, PR #112 (open; W-454b1 pushed, gate to check). api-collection main carries "Estimate the Employer's Deduction".
Current position: m1.20 on dev, staging, prod (v26). Next D-row: D-1225. Next W-id: W-456. V27–V32 pending deploy (runbook §1.20–§1.25).
Next step       : Check PR #112's gate on the W-454b1 commit; then wait for the owner ("take W-454b2" / "next").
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
