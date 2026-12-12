# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : None in flight (W-540d2b committed and pushed, D-1337).
Stage           : IDLE — ready for the W-540d2c Stage 2 plan (a late trade rebuilds its key; needs a probe first).
Last item commit: "portfolio W-540d2b: keep what a rebuild changed and let the holder read it — D-1337"
Branch / PR     : m1.29-runlog (from master b71fcd9d, tag m1.29; pushed; no PR yet). W-545, W-546, W-540d2a and W-540d2b are on it, unreleased.
Current position: m1.29 (v50) on dev, staging, prod. Next D-row: D-1338. Next W-id: W-547. Runbook §1: §1.3, §1.5, §1.11, §1.47; next §1.48. Next Flyway: V52.
Files touched   : none (W-540d2b committed). AGENTS.md and .DS_Store are untracked, unrelated leftovers.
Next step       : Stage 2 (EXPLAIN) for W-540d2c (a trade dated before its key's last entry rebuilds the key in the trade's own transaction), with a probe first, per plans/W-540d2.md. Do not start until the owner says so.
Rules learned   : one PR only; no @JsonFormat on a response's datetime (WireTimeFormat). A runbook number is never reused (§1.46 used and removed with m1.29, so d2b is §1.47). OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. Integration fixtures name holders via AbstractIntegrationTest.ownHolderId/holderId.
Flags for owner : Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. Dumps *-pre-m1.29 etc. in ~/wealthlens-runs (personal data). W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525. W-545/W-546/d2a/d2b are proven only by integration tests until a later dry run; §1.47 is pending on dev, staging and prod.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # clean except untracked AGENTS.md / .DS_Store
git branch --show-current                       # m1.29-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
