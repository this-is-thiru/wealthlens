# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-456 DONE (D-1232), close-out staged, awaiting the owner's "commit it". W-457 placed (s.392 / s.192 remainder).
Stage           : session 146 (2026-12-05) closed W-455b on m1.20-runlog (w-455 and m1.20-runlog had met at a2943971).
Last item commit: "taxplanning W-455b: read the AIS, Form No. 168, from the portal's PDF — Part A's PAN and every Part B item with its detail, the headings as pack data; D-1230"
Branch / PR     : m1.20-runlog, PR #112 (open; gate green on 50d51661). api-collection main carries the W-455b docs. The wealthlens-w455 worktree (branch w-455) is behind; remove it or fast-forward when the owner says.
Current position: m1.20 on dev, staging, prod (v26). Next D-row: D-1233. Next W-id: W-458. V27–V32 pending deploy (runbook §1.20–§1.25).
Next step       : On "commit it": commit W-456 (named paths) and api-collection's 3 files, push both. Then "next".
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