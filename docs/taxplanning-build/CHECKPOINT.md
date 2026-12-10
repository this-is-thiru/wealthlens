# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : none in progress — W-524 done (D-1315).
Stage           : DONE — W-524 committed and pushed (V47 CHECK constraints + runbook §1.42 + W-539 removal row; WL-A-2 republished, WL-28 child created).
Last item commit: "taxplanning W-524: require ISIN on security rows and forbid it on non-security rows in PostgreSQL (V47, runbook §1.42); D-1315"
Branch / PR     : m1.27-runlog (PR #119, from master e6b33b51, tag m1.27). Worktree ../wealthlens-m1.27 at tag m1.27.
Current position: m1.27 on dev, staging, prod (v46). Next D-row: D-1316. Next W-id: W-540. Runbook §1: §1.3, §1.5, §1.11, §1.42 (V47, removal W-539); next number §1.43. Next Flyway: V48.
Next step       : Check PR #119's pipeline for W-524; merge/deploy PR #119 or start next open item (W-525 needs S2/S3 sources first; otherwise W-530 in Phase 4) on "next".
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength (1,500 now); CorporateActionIntegrationTest at 1,493. Integration fixtures name holders via AbstractIntegrationTest.ownHolderId/holderId and saveAsset/saveTransaction/saveTradeOutcome. OrbStack may be stopped: `orb start` before integration runs (DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock). Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : AIS: a digit-led row printed right after a table is read as its next row, other columns empty, still SUCCESS (D-1304) — unplaced, owner to place. Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Dumps *-pre-m1.22, *-pre-m1.19 and *-pre-w399 remain in ~/wealthlens-runs (personal data). W-418 needs the broker statement. S2 – S3 (D-1298) need sources before W-525.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # clean (no item in flight)
git branch --show-current                       # m1.27-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
