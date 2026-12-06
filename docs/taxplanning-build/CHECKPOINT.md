# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-503 committed and pushed (PR #117): a draft's four family links are member ids.
Stage           : session 149 (2026-12-06): stage 5, report given; plan steps 1 – 4 ticked. W-507's pipeline fix 0ffa83fc pushed (AccountErasureIntegrationTest).
Last item commit: "taxplanning W-503: name a draft's family member by the member's id, not by position in the family — a member leaving the list would re-point every draft silently; D-1282"
Branch / PR     : m1.25-runlog, PR #117 open (2753a037). Worktree ../wealthlens-m1.25 at tag m1.25.
Current position: m1.25 on dev, staging, prod (v41); PR #117 carries W-507 (V42, not released) and W-503. Next D-row: D-1283. Next W-id: W-513. Runbook §1: §1.33 only.
Next step       : check PR #117's pipeline (0ffa83fc and W-503); then the next item from BACKLOG. Release W-507 + W-503 with the next release (owner).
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
