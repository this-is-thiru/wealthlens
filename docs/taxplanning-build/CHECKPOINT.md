# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-540d1a — trade replay and dry run (plans/W-540d1.md).
Stage           : DONE — committed & pushed (D-1330).
Last item commit: "portfolio W-540d1a: add a holding replay of trades and an admin dry run of its differences — D-1330"
Branch / PR     : m1.28-runlog (PR #120, from master eadf0aad, tag m1.28). Worktree ../wealthlens-m1.28 at tag m1.28.
Current position: m1.28 on dev, staging, prod (v47). Next D-row: D-1331. Next W-id: W-544 (W-543 placed for §1.45 removal). Runbook §1: §1.3, §1.5, §1.11, §1.42 (V47, W-539), §1.43 (V48, W-541), §1.44 (V49, W-542), §1.45 (V50, W-543); next §1.46. Next Flyway: V51.
Next step       : Check PR #120's pipeline for "portfolio: cover the demerger split of a never-stored lot" (gate was red: TradeOutcomeRecorder 0.83 < 0.85 branches). Then owner decides plans/m1.29-release.md (recommended: W-540d1b first, then merge, tag m1.29, deploy-m1.29.sh per database). Then plan W-540d1b.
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
