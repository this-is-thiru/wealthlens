# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-540e2a DONE (D-1351) — Apply splits and bonuses from recorded history (plans/W-540e2a.md).
Stage           : closed on owner review and pushed. Maven validate and 27 targeted tests passed. The PostgreSQL fixture awaits the PR #121 run.
Last item commit: "portfolio W-540e2a: apply splits and bonuses from recorded history — D-1351"
Branch / PR     : m1.29-runlog (from master b71fcd9d, tag m1.29) → PR #121. W-545, W-546, W-540d2a – W-540d2c, W-547, W-540d3a, W-540e1 and later items on the branch are unreleased.
Current position: m1.29 (v50) on dev, staging, prod. Next D-row: D-1352. Next W-id: W-552. Runbook §1: §1.3, §1.5, §1.11, §1.47, §1.48 (W-540d3c), §1.49 (W-540d4, V52), next §1.50. Next Flyway: V53.
Files touched   : none uncommitted (AGENTS.md and .DS_Store untracked and unrelated; W-540e2a-resume-2026-12-13.zip kept local and not staged).
Next step       : check the PostgreSQL regression of PR #121 for W-540e2a. Then explain W-540e2b (demerger credit provenance). W-540e3, W-540f and W-540g follow.
Rules learned   : one PR only; LocalDate responses use TCollectionUtil.DATE_FORMAT, no @JsonFormat on a datetime. A runbook number is never reused. OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. -Dtest=Name skips @Nested classes, quote Name*. A gate failure with unit+integration green may be infrastructure (Maven Central 429) — read the gate log; a re-run clears it.
Flags for owner : Review of d2a – d3b (2026-12-12): real, builds, bites; §1.47 column count was wrong; both findings fixed by W-549. WL-59 tracks §1.48's removal. opencode was running alongside this session. Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525. §1.47 is pending on dev, staging and prod.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.29-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
