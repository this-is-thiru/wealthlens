# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-566 DONE (D-1388) — W-540n1 CI gate fixes committed & pushed for m1.32.
Stage           : Check PR #124 CI on W-566, then merge PR #124, tag m1.32, and deploy dev -> staging -> prod.
Last item commit: "test W-566: repair W-540n1 CI gate fixtures and branch coverage — D-1388"
Branch / PR     : m1.31.1-runlog → PR #124. Unreleased: W-489c, W-489d, W-563, W-564, W-550, W-497, W-504a, W-504b, W-221a, W-540i1, W-540h1, W-540i2, W-565, W-540n1, W-566.
Current position: m1.31.1 (v55) on staging, prod; m1.31 on dev. Next D-row: D-1389. Next W-id: W-567. Runbook §1: §1.3, §1.5, §1.11, §1.54, next §1.55. Next Flyway: V58.
Files touched   : none uncommitted. Untracked: AGENTS.md, .DS_Store.
Next step       : Check PR #124’s gate on W-566; when green, merge PR #124 -> master, tag m1.32, deploy dev -> staging -> prod (V56 + V57 + runbook §1.54), and log the deploy.
Rules learned   : Workflow split (owner, 2026-12-14): coordinator plans 2 items at a time + reviews/commits; Codex executes 1 item per session. one PR only; LocalDate responses use TCollectionUtil.DATE_FORMAT, no @JsonFormat on a datetime. A runbook number is never reused. OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. -Dtest=Name skips @Nested classes, quote Name*. A gate failure with unit+integration green may be infrastructure (Maven Central 429) — read the gate log; a re-run clears it. A demerger credit's parent link is the parent lot's FIRST BUY TRANSACTION ID, not its own id (a stored lot id is a fresh UUID). A service that reads "today" takes the injected Clock (LocalDate.now(clock)), or no_time_without_the_clock fails.
Flags for owner : Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.31.1-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
