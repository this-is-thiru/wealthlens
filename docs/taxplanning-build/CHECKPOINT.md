# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : None in flight (W-540d1b2 committed and pushed, D-1332; WL-A-2 republished for §1.46).
Stage           : IDLE — ready for m1.29 merge and deploy (plans/m1.29-release.md step 2).
Last item commit: "portfolio W-540d1b2: replay performed demergers across parent, main and child holding families and add runbook §1.46 dry run — D-1332"
Branch / PR     : m1.28-runlog (PR #120, from master eadf0aad, tag m1.28). Worktree ../wealthlens-m1.28 at tag m1.28.
Current position: m1.28 on dev, staging, prod (v47). Next D-row: D-1333. Next W-id: W-545 (W-544 placed for §1.46 removal). Runbook §1: §1.3, §1.5, §1.11, §1.42 (V47, W-539), §1.43 (V48, W-541), §1.44 (V49, W-542), §1.45 (V50, W-543), §1.46 (dry run, W-544); next §1.47. Next Flyway: V51.
Next step       : Check PR #120 pipeline for W-540d1b2. Then m1.29 (plans/m1.29-release.md step 2: owner says "go with it" → merge PR #120, tag m1.29, write ~/wealthlens-runs/deploy-m1.29.sh with §1.43 – §1.46).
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
