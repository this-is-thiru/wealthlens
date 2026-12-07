# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-516 committed and pushed (PR #117): house property leaves out only what s.130/s.131 allow; runbook §1.35, removal W-517 (WL-55). Phase 1 done.
Stage           : session 151 (2026-12-07): stage 6, committed and pushed; WL-A-2 republished.
Last item commit: "taxplanning W-516: leave out of house property only the interest s.130 / s.131 allow, and only in a run where either applies — interest above the limit or on a failing loan was deducted nowhere; D-1290"
Branch / PR     : m1.25-runlog, PR #117 open (W-493 run green on e0c73aab; W-516 pushed). Worktree ../wealthlens-m1.25 at tag m1.25.
Current position: m1.25 on dev, staging, prod (v41); PR #117 carries W-507 (V42, not released), W-503, W-486, W-487, W-488, W-490, W-491, W-492, W-493 and W-516. Next D-row: D-1291. Next W-id: W-518. Runbook §1: §1.33, §1.34, §1.35.
Next step       : check PR #117's pipeline for W-516; then "next" picks from BACKLOG (Phase 1 is done).
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength (1,500 now). Integration fixtures name holders via AbstractIntegrationTest.ownHolderId/holderId. OrbStack may be stopped: `orb start` before integration runs (DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock). Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Dumps *-pre-m1.22, *-pre-m1.19 and *-pre-w399 remain in ~/wealthlens-runs (personal data). W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # clean (or only untracked .DS_Store)
git branch --show-current                       # m1.25-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.