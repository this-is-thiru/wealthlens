# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-493 committed and pushed (PR #117): withheld rows chosen on the law; claims and document checklist no longer 500 with employer NPS.
Stage           : session 151 (2026-12-07): stage 6, committed and pushed.
Last item commit: "taxplanning W-493: choose a withheld row on the law in every rule set, and write the employer-pension and lump-sum lines nil with the Withheld verdict — pricing claims threw for every draft with an employer NPS contribution; D-1289"
Branch / PR     : m1.25-runlog, PR #117 open (W-492 run green on 3ac4e95e; W-493 pushed). Worktree ../wealthlens-m1.25 at tag m1.25.
Current position: m1.25 on dev, staging, prod (v41); PR #117 carries W-507 (V42, not released), W-503, W-486, W-487, W-488, W-490, W-491, W-492 and W-493. Next D-row: D-1290. Next W-id: W-517. Runbook §1: §1.33, §1.34.
Next step       : check PR #117's pipeline for W-493; then W-516 (Phase 1, last).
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