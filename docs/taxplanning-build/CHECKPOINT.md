# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : none in progress — W-538 done (D-1314).
Stage           : DONE — W-538 committed and pushed; §1.41 and DuplicateBuyCleanupIntegrationTest removed, WL-A-2 republished, WL-57 closed.
Last item commit: "taxplanning W-538: remove runbook §1.41 and DuplicateBuyCleanupIntegrationTest — prod cleanup logged (47a00e8e); D-1314"
Branch / PR     : m1.27-runlog (PR #119, from master e6b33b51, tag m1.27). Worktree ../wealthlens-m1.27 at tag m1.27.
Current position: m1.27 on dev, staging, prod (v46). Next D-row: D-1315. Next W-id: W-539. Runbook §1: §1.3, §1.5, §1.11 (the owner's registers); next number §1.42. Next Flyway: V47.
Next step       : Check PR #119's pipeline; merge PR #119 or start W-524 (ISIN required in the schema; Phase 3) on "next".
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength (1,500 now); CorporateActionIntegrationTest at 1,493. Integration fixtures name holders via AbstractIntegrationTest.ownHolderId/holderId. OrbStack may be stopped: `orb start` before integration runs (DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock). Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : AIS: a digit-led row printed right after a table is read as its next row, other columns empty, still SUCCESS (D-1304) — unplaced, owner to place. Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Dumps *-pre-m1.22, *-pre-m1.19 and *-pre-w399 remain in ~/wealthlens-runs (personal data). W-418 needs the broker statement. S2 – S3 (D-1298) need sources before W-525.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # clean (no item in flight)
git branch --show-current                       # m1.27-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
