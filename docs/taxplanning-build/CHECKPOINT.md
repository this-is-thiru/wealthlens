# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-497 DONE (D-1378). W-504a committing next (D-1379).
Stage           : Committing W-497, then W-504a.
Last item commit: "build W-497: enforce test method naming in Checkstyle and assert all-brokers marker rows — D-1378"
Branch / PR     : m1.31.1-runlog → PR #124. Unreleased: W-489c, W-489d, W-563, W-564, W-550, W-497 (+ W-504a uncommitted).
Current position: m1.31.1 (v55) on staging, prod; m1.31 on dev. Next D-row: D-1379. Next W-id: W-565. Runbook §1: §1.3, §1.5, §1.11, next §1.54. Next Flyway: V56.
Files touched   : W-504a uncommitted. Untracked: AGENTS.md, .DS_Store.
Next step       : Commit W-504a (D-1379) and push m1.31.1-runlog.
Rules learned   : Workflow split (owner, 2026-12-14): coordinator plans 2 items at a time; opencode models execute and write code. one PR only; LocalDate responses use TCollectionUtil.DATE_FORMAT, no @JsonFormat on a datetime. A runbook number is never reused. OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. -Dtest=Name skips @Nested classes, quote Name*. A gate failure with unit+integration green may be infrastructure (Maven Central 429) — read the gate log; a re-run clears it. A demerger credit's parent link is the parent lot's FIRST BUY TRANSACTION ID, not its own id (a stored lot id is a fresh UUID). A service that reads "today" takes the injected Clock (LocalDate.now(clock)), or no_time_without_the_clock fails.
Flags for owner : Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.31.1-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
