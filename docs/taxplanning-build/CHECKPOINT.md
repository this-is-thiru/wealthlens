# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-540c1 — applied-action ledger replacing the date watermark (plans/W-540c1.md).
Stage           : DONE — committed & pushed (D-1328).
Last item commit: "corporate W-540c1: replace date watermark with applied-action ledger and V49 backfill — D-1328"
Branch / PR     : m1.28-runlog (PR #120, from master eadf0aad, tag m1.28). Worktree ../wealthlens-m1.28 at tag m1.28.
Current position: m1.28 on dev, staging, prod (v47). Next D-row: D-1329. Next W-id: W-543 (W-542 placed for §1.44 removal). Runbook §1: §1.3, §1.5, §1.11, §1.42 (V47, W-539), §1.43 (V48, W-541), §1.44 (V49, W-542); next §1.45. Next Flyway: V50.
Next step       : Check PR #120's pipeline for W-540c1. Then plan W-540c2 (corporate action facts, window, legs & 5 shapes, V50) per plans/W-540c.md.
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered. W-540: facts only from cited sources; blocked facts are refused, never guessed. OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. Integration fixtures name holders via AbstractIntegrationTest.ownHolderId/holderId.
Flags for owner : Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. Dumps *-pre-m1.28 etc. in ~/wealthlens-runs (personal data). W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # clean (no item in flight)
git branch --show-current                       # m1.28-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
