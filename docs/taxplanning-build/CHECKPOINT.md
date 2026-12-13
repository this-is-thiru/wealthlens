# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-540e2b1, W-540e2b2, W-553 DONE (D-1353 – D-1355), one commit (shared files), plans/W-540e2b1.md.
Stage           : closed on owner review and pushed to PR #121; gate to be read. WL-A-2 republished for §1.50.
Last item commit: "portfolio W-540e2b1, W-540e2b2, W-553: link demerger credits to their parent lot and apply demergers from history — D-1353, D-1354, D-1355"
Branch / PR     : m1.29-runlog (from master b71fcd9d, tag m1.29) → PR #121. W-545, W-546, W-540d2a – W-540d2c, W-547, W-540d3a, W-540e1, W-540e2a, W-552, W-540e2b1, W-540e2b2 and W-553 are unreleased.
Current position: m1.29 (v50) on dev, staging, prod. Next D-row: D-1356. Next W-id: W-554. Runbook §1: §1.3, §1.5, §1.11, §1.47, §1.48 (W-540d3c), §1.49 (W-540d4, V52), §1.50 (W-540e2b1, V53), next §1.51. Next Flyway: V54.
Files touched   : none of the batch uncommitted. Untracked: AGENTS.md, .DS_Store, two session zips (not staged).
Next step       : read PR #121's gate for this commit. Then explain W-540e3 (ex-date boundary in trade intake) — decisions first, as W-540e2 did.
Rules learned   : one PR only; LocalDate responses use TCollectionUtil.DATE_FORMAT, no @JsonFormat on a datetime. A runbook number is never reused. OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. -Dtest=Name skips @Nested classes, quote Name*. A gate failure with unit+integration green may be infrastructure (Maven Central 429) — read the gate log; a re-run clears it. A demerger credit's parent link is the parent lot's FIRST BUY TRANSACTION ID, not its own id (a stored lot id is a fresh UUID).
Flags for owner : The batch went in as one commit, not three: its parts share CorporateActionService and HoldingReplay hunks. Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525. §1.47 is pending on dev, staging and prod.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.29-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
