# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-533, W-534 done (D-1308, D-1309). m1.27 prep complete; W-536 (release per database) next, after the merge. W-537 (prod duplicate trades) placed.
Stage           : session 155 (2026-12-08): W-531 – W-534 committed and pushed.
Last item commit: "docs W-534: give the test codes made-up ISINs instead of deleting rows — the owner keeps the test rows, and a real account's single trade cannot be removed without leaving its charges in its P&L; D-1309"
Branch / PR     : m1.26-runlog (from master 66669eaa; run log a7efd33b), up to date with origin, no PR yet. Worktree ../wealthlens-m1.26 at tag m1.26.
Current position: m1.26 on dev, staging, prod (v43). Next D-row: D-1310. Next W-id: W-538. Runbook §1: only §1.3, §1.5, §1.11 (the owner's registers); next number §1.41; §1.40 is W-532's (removal W-535); §1.38 is W-521's (removal W-528), §1.39 W-522's (removal W-529). Next Flyway: V47.
Next step       : plan W-536: merge m1.26-runlog to master, then the per-database release checklist (dump, §1.39 precheck, post aliases-<env>.json, deploy-m1.27.sh, renames, folds, §1.39 fill, run log).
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
