# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : none in progress — W-537 done (D-1313).
Stage           : DONE — W-537 (a2cd2e66) and its prod run (2026-12-09, DELETE 2; lots 1.87, 3.53) logged and committed.
Last item commit: "runbook W-537: log §1.41 on prod — both repeats deleted and the lots back to 1.87 and 3.53, so W-538 can remove the entry"
Branch / PR     : m1.27-runlog (PR #119, from master e6b33b51, tag m1.27). Worktree ../wealthlens-m1.27 at tag m1.27.
Current position: m1.27 on dev, staging, prod (v46). Next D-row: D-1314. Next W-id: W-539. Runbook §1: §1.3, §1.5, §1.11 (the owner's registers) and §1.41 (W-537, prod only); next number §1.42. Next Flyway: V47.
Next step       : owner deletes ~/wealthlens-runs/prod-w537-*.csv; then W-538 (remove §1.41 and DuplicateBuyCleanupIntegrationTest; WL-57) on "next". Check PR #119's pipeline first.
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength (1,500 now); CorporateActionIntegrationTest at 1,493. Integration fixtures name holders via AbstractIntegrationTest.ownHolderId/holderId. OrbStack may be stopped: `orb start` before integration runs (DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock). Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : AIS: a digit-led row printed right after a table is read as its next row, other columns empty, still SUCCESS (D-1304) — unplaced, owner to place. Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Dumps *-pre-m1.22, *-pre-m1.19 and *-pre-w399 remain in ~/wealthlens-runs (personal data). W-418 needs the broker statement. S2 – S3 (D-1298) need sources before W-525.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # uncommitted plans/W-537.md, BACKLOG.md, CHECKPOINT.md while EXPLAINED
git branch --show-current                       # m1.27-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
