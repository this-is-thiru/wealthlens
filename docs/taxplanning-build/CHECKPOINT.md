# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : None in flight (W-547 committed and pushed, D-1339). Next: W-540d3a (plan written, awaits approval).
Stage           : IDLE — check PR #121's gate at the next natural point (the W-547 commit re-ran the pipeline); else await d3a's approval.
Last item commit: "portfolio W-547: serialise the V2 trade path per holding key, and repair the erasure unit test — D-1339"
Branch / PR     : m1.29-runlog (from master b71fcd9d, tag m1.29) → PR #121 (OPEN; gate had failed on W-547's two defects; the W-547 commit re-runs it). W-545, W-546 and W-540d2a – W-540d2c are on it, unreleased.
Current position: m1.29 (v50) on dev, staging, prod. Next D-row: D-1340. Next W-id: W-548. Runbook §1: §1.3, §1.5, §1.11, §1.47; next §1.48. Next Flyway: V52.
Files touched   : none committed beyond W-547. plans/W-540d3.md and plans/W-540d3a.md remain UNCOMMITTED (d3's, to ride with d3a's commit). AGENTS.md/.DS_Store untracked.
Next step       : Owner approves W-540d3a (plans/W-540d3a.md, board E). Then probe red-first, build, verify, report. Check PR #121's gate when convenient, never by waiting. No commit without the owner's word.
Rules learned   : one PR only; no @JsonFormat on a response's datetime (WireTimeFormat). A runbook number is never reused. OrbStack: DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock. -Dtest=Name skips @Nested classes, quote Name*. The V2 trade route answers plain text, not JSON. A hand-built @InjectMocks service moves with every new constructor dependency — list that unit test in the verify set. Commenting out a call leaves an unused import, which spotless:check fails.
Flags for owner : Machine runs hot: Maven under nice -n 19, <= 6 classes per -Dtest. Dumps *-pre-m1.29 etc. in ~/wealthlens-runs (personal data). W-540l needs a Zerodha external tradebook sample. S2 – S3 (D-1298) need sources before W-525. W-545/W-546/d2a – d2c are proven only by integration tests until a later dry run; §1.47 is pending on dev, staging and prod.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # plans/W-540d3.md + plans/W-540d3a.md uncommitted (d3); AGENTS.md/.DS_Store untracked
git branch --show-current                       # m1.29-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
