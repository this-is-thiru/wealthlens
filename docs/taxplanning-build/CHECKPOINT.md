# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-552 DONE (D-1352) — restored the allotment-date refusal and proved E10 on recorded history (plans/W-552.md).
Stage           : closed on owner review and pushed to PR #121. validate and 65 targeted tests passed; the gate on this commit is to be read.
Last item commit: "corporate W-552: restore the allotment-date refusal and prove E10 on recorded history — D-1352"
Branch / PR     : m1.29-runlog (from master b71fcd9d, tag m1.29) → PR #121. W-545, W-546, W-540d2a – W-540d2c, W-547, W-540d3a, W-540e1, W-540e2a and W-552 are unreleased.
Current position: m1.29 (v50) on dev, staging, prod. Next D-row: D-1353. Next W-id: W-554. Runbook §1: §1.3, §1.5, §1.11, §1.47, §1.48 (W-540d3c), §1.49 (W-540d4, V52), next §1.50. Next Flyway: V53.
Files touched   : none of the item uncommitted. Untracked: AGENTS.md, .DS_Store, two session zips (not staged).
Next step       : read PR #121's gate for the W-552 commit. Then explain W-540e2b (demerger credit provenance). W-553, W-540e3, W-540f, W-540g follow.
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
