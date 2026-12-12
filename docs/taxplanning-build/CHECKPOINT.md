# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : None in flight (W-546 committed and pushed, D-1335).
Stage           : IDLE — ready for the W-540d2 Stage 2 plan (rebuild writes and corrections).
Last item commit: "portfolio W-546: match applied-action ledger rows that name no account holder in the holding rebuild dry run — D-1335"
Branch / PR     : m1.29-runlog (from master b71fcd9d, tag m1.29; pushed to origin; no PR yet). Worktree ../wealthlens-m1.29 at tag m1.29.
Current position: m1.29 (v50) on dev, staging, prod. W-545 and W-546 are on m1.29-runlog, not yet released. Next D-row: D-1336. Next W-id: W-547. Runbook §1: §1.3, §1.5, §1.11; next §1.47. Next Flyway: V51.
Next step       : Stage 2 (EXPLAIN) for W-540d2 (rebuild writes and corrections; holding_corrections V51; whether V1 or flowless keys are rewritten decided in its plan), per plans/W-540d.md. Probe the core change and list every moving test first.
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered. W-540: facts only from cited sources; blocked facts are refused, never guessed. OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. Integration fixtures name holders via AbstractIntegrationTest.ownHolderId/holderId.
Flags for owner : Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. Dumps *-pre-m1.29 etc. in ~/wealthlens-runs (personal data). W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525. The dry run (runbook §1.46) was removed after m1.29; W-545 and W-546 are unproven on the real databases until a later release is dry-run again.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # clean (no item in flight)
git branch --show-current                       # m1.29-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
