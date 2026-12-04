# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-454a DONE (D-1222, committed and closed). Next open: W-454b (F12.2, the employer's full-year estimate; reads s.392 / 1961 s.192 from the Gazette first).
Stage           : session 145 (2026-12-04) closed W-453a – c; placed F12 as W-454 (split a – d, D-1221) and W-455 (AIS / 26AS import); planned, built and closed W-454a.
Last item commit: "taxplanning W-454a: record each employment's year as its employer saw it — joining, leaving, payslips, pay changes and its regime — for the salary TDS projection; W-454 split (D-1221); D-1222"
Branch / PR     : m1.20-runlog, PR #112 (open; W-454a pushed, gate to check). api-collection main carries "Enter the Employer's Year".
Current position: m1.20 on dev, staging, prod (v26). Next D-row: D-1223. Next W-id: W-456. V27–V32 pending deploy (runbook §1.20–§1.25).
Next step       : Check PR #112's gate on the W-454a commit; then wait for the owner ("take W-454b" / "next").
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
