# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-540d3c — DONE (D-1342), committed and pushed to PR #121.
Stage           : closed. Pipeline run on the d3c commit to check (never wait).
Last item commit: "portfolio W-540d3c: nothing waits for a corporate action — D-1342"
Branch / PR     : m1.29-runlog (from master b71fcd9d, tag m1.29) → PR #121 (OPEN; all checks passed on the d3b commit). W-545, W-546, W-540d2a – W-540d2c, W-547, W-540d3a and W-540d3b are on it, unreleased.
Current position: m1.29 (v50) on dev, staging, prod. Next D-row: D-1343. Next W-id: W-549. Runbook §1: §1.3, §1.5, §1.11, §1.47, §1.48 (d3c, (D-?)); next §1.49. Next Flyway: V52.
Files touched   : none uncommitted (AGENTS.md, .DS_Store untracked, unrelated).
Next step       : check PR #121's pipeline on the d3c commit; then the next open W-540 item from BACKLOG.md (W-540m after the release, once §1.48 is logged everywhere).
Rules learned   : one PR only; LocalDate responses use TCollectionUtil.DATE_FORMAT, no @JsonFormat on a datetime. A runbook number is never reused. OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. -Dtest=Name skips @Nested classes, quote Name*. A gate failure with unit+integration green may be infrastructure (Maven Central 429) — read the gate log; a re-run clears it.
Flags for owner : Review of d2a – d3b (2026-12-12): real, builds, bites; §1.47 column count was wrong; W-547's lock has no red test; HoldingRebuild.fromDateOf can throw on a changed key with no replayed lot (Noted). opencode was running alongside this session. Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525. §1.47 is pending on dev, staging and prod.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # only untracked AGENTS.md / .DS_Store
git branch --show-current                       # m1.29-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
