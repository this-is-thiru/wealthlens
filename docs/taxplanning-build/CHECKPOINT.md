# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-540a — one trade intake (plans/W-540a.md); W-540 design in plans/W-540.md.
Stage           : BUILT — targeted green, awaiting the owner's "commit it".
Last item commit: "portfolio W-540a: route every trade through one intake whose ordered checks guard each route — the seam W-540 builds on, with no behaviour change — D-1324"
Branch / PR     : m1.28-runlog (PR #120, from master eadf0aad, tag m1.28). Worktree ../wealthlens-m1.28 at tag m1.28.
Current position: m1.28 on dev, staging, prod (v47). Next D-row: D-1325. Next W-id: W-541. Runbook §1: §1.3, §1.5, §1.11, §1.42 (V47, removal W-539); next number §1.43. Next Flyway: V48.
Next step       : On "commit it": commit W-540a, push, check PR #120's pipeline. Then plan W-540b (pending-trade store).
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
