# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-554 DONE (D-1359): m1.30 (v53) on dev, staging, prod; close-out committed and pushed; dumps deleted.
Stage           : idle — pick the next item from BACKLOG.
Last item commit: "docs W-554: log m1.30 on dev, staging and prod and remove runbook §1.47, §1.49, §1.50 — D-1359"
Branch / PR     : m1.30-runlog (from master 6e7b4759, tag m1.30) → PR to open with the close-out commit.
Current position: m1.30 (v53) on dev, staging, prod. Next D-row: D-1360. Next W-id: W-557. Runbook §1: §1.3, §1.5, §1.11, §1.48 (until W-540m), next §1.51. Next Flyway: V54.
Files touched   : none uncommitted. Untracked: AGENTS.md, .DS_Store.
Next step       : owner picks the next item; W-540m is now unblocked (§1.48 logged on every database).
Rules learned   : one PR only; LocalDate responses use TCollectionUtil.DATE_FORMAT, no @JsonFormat on a datetime. A runbook number is never reused. OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. -Dtest=Name skips @Nested classes, quote Name*. A gate failure with unit+integration green may be infrastructure (Maven Central 429) — read the gate log; a re-run clears it. A demerger credit's parent link is the parent lot's FIRST BUY TRANSACTION ID, not its own id (a stored lot id is a fresh UUID).
Flags for owner : W-556 built and verified (no-ex-date boundary = record date); awaiting review. W-554 paused at row 1 until W-556 commits. Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525. §1.47 is pending on dev, staging and prod.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.29-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
