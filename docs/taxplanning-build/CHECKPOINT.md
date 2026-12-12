# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : None in flight (W-540d3a committed and pushed, D-1340). Next: W-540d3b (plan not yet written).
Stage           : IDLE — check PR #121's gate at the next natural point (the W-540d3a commit re-ran the pipeline); else start d3b.
Last item commit: "portfolio W-540d3a: rebuild the keys a performed action reaches — D-1340"
Branch / PR     : m1.29-runlog (from master b71fcd9d, tag m1.29) → PR #121 (OPEN; gate passed on the W-547 commit; the d3a commit re-runs it). W-545, W-546, W-540d2a – W-540d2c, W-547 and W-540d3a are on it, unreleased.
Current position: m1.29 (v50) on dev, staging, prod. Next D-row: D-1341. Next W-id: W-548. Runbook §1: §1.3, §1.5, §1.11, §1.47; next §1.48. Next Flyway: V52.
Files touched   : none (W-540d3a committed). AGENTS.md and .DS_Store are untracked, unrelated leftovers.
Next step       : Stage 2 (EXPLAIN) for W-540d3b (the quarterly PUT /perform route answers what it performed and the keys it rebuilt; api-collection), with a probe first, on the owner's word. d3c then carries the waiting flow's retirement and the generalised performed-action guard.
Rules learned   : one PR only; no @JsonFormat on a response's datetime (WireTimeFormat). A runbook number is never reused. OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. -Dtest=Name skips @Nested classes, quote Name*. Check a guard's removal against every route that reaches the hazard, not only the route the plan named.
Flags for owner : Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. Dumps *-pre-m1.29 etc. in ~/wealthlens-runs (personal data). W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525. §1.47 is pending on dev, staging and prod.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # clean except untracked AGENTS.md / .DS_Store
git branch --show-current                       # m1.29-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
