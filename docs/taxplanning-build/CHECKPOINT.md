# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-558 (D-1363), W-540g (D-1364) and W-540j (D-1365) DONE, pushed. Next: W-540k (plans/W-540k.md, V55, §1.53), then W-540o, W-540p — separate opencode sessions.
Stage           : idle — read PR #122 gate on the W-540g/j commit; opencode starts W-540k.
Last item commit: "portfolio W-540g, W-540j: accept the Fyers "-" product and letter ids, and store each trade's nature with intraday making no lot — D-1364, D-1365"
Branch / PR     : m1.30-runlog (from master 6e7b4759) → PR #122: W-554 close-out, W-540m, W-557, W-540f, W-558, W-540g, W-540j. Unreleased: W-540m, W-540f, W-540g (§1.51), W-540j (V54, §1.52).
Current position: m1.30 (v53) on dev, staging, prod. Next D-row: D-1366. Next W-id: W-560. Runbook §1: §1.3, §1.5, §1.11, §1.51 (W-540g), §1.52 (W-540j, V54), next §1.53. Next Flyway: V55.
Files touched   : none uncommitted. Untracked: AGENTS.md, .DS_Store.
Next step       : gate green → opencode builds W-540k whole (plans/W-540k.md) → Claude reviews → commit.
Rules learned   : one PR only; LocalDate responses use TCollectionUtil.DATE_FORMAT, no @JsonFormat on a datetime. A runbook number is never reused. OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. -Dtest=Name skips @Nested classes, quote Name*. A gate failure with unit+integration green may be infrastructure (Maven Central 429) — read the gate log; a re-run clears it. A demerger credit's parent link is the parent lot's FIRST BUY TRANSACTION ID, not its own id (a stored lot id is a fresh UUID).
Flags for owner : Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # must match "Files touched"
git branch --show-current                       # m1.29-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
