# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-540e3 DONE (D-1356) and W-555 DONE (D-1357), pushed. W-554 (merge PR #121 + deploy m1.30, plans/W-554.md) APPROVED, row 1 next.
Stage           : W-554 row 1: read PR #121's gate on the W-540e3 commit.
Last item commit: "portfolio W-540e3: apply corporate actions to trades by ex-date, not record date — D-1356"
Branch / PR     : m1.29-runlog (from master b71fcd9d, tag m1.29) → PR #121. W-545 … W-553, W-540e3 and W-555 are unreleased; they ship as m1.30 (W-554).
Current position: m1.29 (v50) on dev, staging, prod. Next D-row: D-1358. Next W-id: W-556. Runbook §1: §1.3, §1.5, §1.11, §1.47, §1.48 (W-540d3c), §1.49 (W-540d4, V52), §1.50 (W-540e2b1, V53), next §1.51. Next Flyway: V54.
Files touched   : none of the items uncommitted. Untracked: AGENTS.md, .DS_Store, two session zips (not staged).
Next step       : W-554 row 1 (gate green on the last commit) → row 2 owner merges PR #121 → row 3 tag m1.30 → row 4 §1.48 drain → row 5 Claude writes deploy-m1.30.sh → rows 6–9.
Rules learned   : one PR only; LocalDate responses use TCollectionUtil.DATE_FORMAT, no @JsonFormat on a datetime. A runbook number is never reused. OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. -Dtest=Name skips @Nested classes, quote Name*. A gate failure with unit+integration green may be infrastructure (Maven Central 429) — read the gate log; a re-run clears it. A demerger credit's parent link is the parent lot's FIRST BUY TRANSACTION ID, not its own id (a stored lot id is a fresh UUID).
Flags for owner : W-540e3 + W-555 built and verified; awaiting review. The W-540e3 ex-date tests live in a new ExDateBoundaryIntegrationTest (PortfolioIntegrationTest hit checkstyle's 1500-line FileLength limit) and the two E3 cases in LateActionRebuildIntegrationTest (real lots). The e2b batch went in as one commit, not three (shared hunks). Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525. §1.47 is pending on dev, staging and prod.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.29-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
