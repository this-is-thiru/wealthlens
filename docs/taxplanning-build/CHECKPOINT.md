# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : None in flight (W-540d2a committed and pushed, D-1336).
Stage           : IDLE — ready for the W-540d2b Stage 2 plan (corrections table, its route, runbook §1.47).
Last item commit: "portfolio W-540d2a: rebuild one holding's lots, outcomes and P&L gains from its replay — D-1336"
Branch / PR     : m1.29-runlog (from master b71fcd9d, tag m1.29; pushed; no PR yet). W-545, W-546 and W-540d2a are on it, unreleased.
Current position: m1.29 (v50) on dev, staging, prod. Next D-row: D-1337. Next W-id: W-547. Runbook §1: §1.3, §1.5, §1.11; next §1.47 (d2b's V51 entry). Next Flyway: V51.
Files touched   : none (W-540d2a committed). AGENTS.md and .DS_Store are untracked, unrelated leftovers.
Next step       : Stage 2 (EXPLAIN) for W-540d2b (holding_corrections V51, its paged route, erasure, runbook §1.47), a probe first, per plans/W-540d2.md. Do not start until the owner says so.
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered. W-540: facts only from cited sources; blocked facts are refused, never guessed. OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. Integration fixtures name holders via AbstractIntegrationTest.ownHolderId/holderId.
Flags for owner : Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. Dumps *-pre-m1.29 etc. in ~/wealthlens-runs (personal data). W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525. Every prod/staging LOT/OUTCOME difference is on a V1/flowless key; W-545/W-546/d2a are proven only by integration tests until a later dry run.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # clean except untracked AGENTS.md / .DS_Store
git branch --show-current                       # m1.29-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
