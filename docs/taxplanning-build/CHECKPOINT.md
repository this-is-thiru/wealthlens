# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-540f DONE (D-1362), pushed to PR #122.
Stage           : idle — read PR #122 gate on the W-540f commit; next in W-540: W-540g (Fyers parser facts, unblocks the BAJAJ file).
Last item commit: "portfolio W-540f: pend a buyback's rows and record the accepted tender at the offer price — D-1362"
Branch / PR     : m1.30-runlog (from master 6e7b4759) → PR #122: W-554 close-out, W-540m, W-557, W-540f. Unreleased: W-540m, W-540f (no migration).
Current position: m1.30 (v53) on dev, staging, prod. Next D-row: D-1363. Next W-id: W-558. Runbook §1: §1.3, §1.5, §1.11, next §1.51. Next Flyway: V54.
Files touched   : none uncommitted. Untracked: AGENTS.md, .DS_Store.
Next step       : check the gate → owner picks the next item (W-540g next in W-540).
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
