# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : None in flight (W-545 committed and pushed, D-1334).
Stage           : IDLE — ready for W-546 (missing applied_corporate_actions ledger rows for 11 keys on staging & prod), then W-540d2.
Last item commit: "portfolio W-545: treat NAME_OR_SYMBOL_CHANGE and ISIN_CHANGE as identity-only no-ops in the holding rebuild dry run — D-1334"
Branch / PR     : m1.29-runlog (from master b71fcd9d, tag m1.29; pushed to origin). Worktree ../wealthlens-m1.29 at tag m1.29.
Current position: m1.29 (v50) on dev, staging, prod. Next D-row: D-1335. Next W-id: W-547 (W-546 · before W-540d2). Runbook §1: §1.3, §1.5, §1.11; next §1.47. Next Flyway: V51.
Next step       : Owner runs read-only SQL check for W-546 on staging (or prod) to see why the 11 keys lack applied_corporate_actions rows; then Stage 2 (EXPLAIN) for W-546, then W-540d2.
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered. W-540: facts only from cited sources; blocked facts are refused, never guessed. OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. Integration fixtures name holders via AbstractIntegrationTest.ownHolderId/holderId.
Flags for owner : Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. Dumps *-pre-m1.29 etc. in ~/wealthlens-runs (personal data). W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # clean (no item in flight)
git branch --show-current                       # m1.29-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
