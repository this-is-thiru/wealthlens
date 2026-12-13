# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-540p DONE (D-1369), pushed — the W-540g batch (W-558, g, j, k, o, p) is closed. Next: owner picks the next batch.
Stage           : idle — read PR #122 gate on the W-540p commit.
Last item commit: "portfolio W-540p: rebuild each late key once after a bulk import or upload, at once before a performed action — D-1369"
Branch / PR     : m1.30-runlog (from master 6e7b4759) → PR #122: W-554 close-out, W-540m, W-557, W-540f, W-558, W-540g, W-540j, W-540k, W-560, W-540o, W-540p. Unreleased: W-540m, W-540f, W-540g (§1.51), W-540j (V54, §1.52), W-540k (V55, §1.53), W-540o, W-540p.
Current position: m1.30 (v53) on dev, staging, prod. Next D-row: D-1370. Next W-id: W-561. Runbook §1: §1.3, §1.5, §1.11, §1.51, §1.52 (V54), §1.53 (V55), next §1.54. Next Flyway: V56.
Files touched   : none uncommitted. Untracked: AGENTS.md, .DS_Store.
Next step       : gate green → "explain next batch" (or merge PR #122 and release m1.31: V54, V55, §1.51 – §1.53).
Rules learned   : one PR only; LocalDate responses use TCollectionUtil.DATE_FORMAT, no @JsonFormat on a datetime. A runbook number is never reused. OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. -Dtest=Name skips @Nested classes, quote Name*. A gate failure with unit+integration green may be infrastructure (Maven Central 429) — read the gate log; a re-run clears it. A demerger credit's parent link is the parent lot's FIRST BUY TRANSACTION ID, not its own id (a stored lot id is a fresh UUID). A service that reads "today" takes the injected Clock (LocalDate.now(clock)), or no_time_without_the_clock fails.
Flags for owner : Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.29-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
