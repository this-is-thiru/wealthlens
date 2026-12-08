# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-531, W-532 done (D-1306, D-1307). m1.27 held until W-533 (ISINs, duplicate pairs) and W-534 (test rows) are done (owner, 2026-12-08).
Stage           : session 155 (2026-12-08): W-531, W-532 committed and pushed.
Last item commit: "portfolio W-532: fold one instrument's codes into one without a corporate action — an ISIN names one code, so a second code's rows could never be filled and W-524's count never reach 0; D-1307"
Branch / PR     : m1.26-runlog (from master 66669eaa; run log a7efd33b), up to date with origin, no PR yet. Worktree ../wealthlens-m1.26 at tag m1.26.
Current position: m1.26 on dev, staging, prod (v43). Next D-row: D-1308. Next W-id: W-536. Runbook §1: only §1.3, §1.5, §1.11 (the owner's registers); next number §1.41; §1.40 is W-532's (removal W-535); §1.38 is W-521's (removal W-528), §1.39 W-522's (removal W-529). Next Flyway: V47.
Next step       : plan W-533 (ISINs from NSE equity list and AMFI scheme list per database; owner confirms duplicate pairs) and W-534 (test rows: read-only owner query first); then merge and deploy m1.27 per database (deploy-m1.27.sh; §1.39 precheck, register, release, §1.40 folds, §1.39 fill).
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength (1,500 now); CorporateActionIntegrationTest at 1,493. Integration fixtures name holders via AbstractIntegrationTest.ownHolderId/holderId. OrbStack may be stopped: `orb start` before integration runs (DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock). Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : AIS: a digit-led row printed right after a table is read as its next row, other columns empty, still SUCCESS (D-1304) — unplaced, owner to place. Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Dumps *-pre-m1.22, *-pre-m1.19 and *-pre-w399 remain in ~/wealthlens-runs (personal data). W-418 needs the broker statement. S2 – S3 (D-1298) need sources before W-525.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # clean (or only untracked .DS_Store)
git branch --show-current                       # m1.26-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
