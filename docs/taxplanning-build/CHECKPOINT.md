# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : None in flight (m1.29 run log + W-539, W-541 – W-544 committed & pushed, D-1333; WL-A-2 republished).
Stage           : IDLE — ready to plan W-545 (and W-546) before W-540d2.
Last item commit: "docs W-539 W-541 W-542 W-543 W-544: log m1.29 deploy on dev, staging and prod, remove runbook §1.42 – §1.46, and place dry-run findings W-545 – W-546 — D-1333"
Branch / PR     : m1.29-runlog (from master b71fcd9d, tag m1.29). Worktree ../wealthlens-m1.29 at tag m1.29.
Current position: m1.29 (v50) on dev, staging, prod. Next D-row: D-1334. Next W-id: W-547 (W-545, W-546 placed before W-540d2). Runbook §1: §1.3, §1.5, §1.11; next §1.47. Next Flyway: V51.
Next step       : Stage 2 (EXPLAIN) for W-545 (replay ignores NAME_OR_SYMBOL_CHANGE and ISIN_CHANGE ledger rows), then W-546 (missing applied_corporate_actions ledger rows for 11 keys), then W-540d2.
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
