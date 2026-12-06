# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-507 (WL-52) built, awaiting "commit it": move and rebuild routes gone, V42 drops account_type and out_sourced_realised_profits_json, P&L holder NOT NULL; W-500 closed; W-512 placed (runbook §1.33).
Stage           : session 149 (2026-12-06): stage 5, report given; targeted classes green locally; plan steps 1 – 4 ticked.
Last item commit: "taxplanning W-507: remove the holder release's one-time move and rebuild with the columns only they read, and make every profit-and-loss row name its holder — runbook §1.31 ran on every database; D-1281"
Branch / PR     : m1.25-runlog, PR #117 open (2753a037). Worktree ../wealthlens-m1.25 at tag m1.25.
Current position: m1.25 on dev, staging, prod (v41). Next D-row: D-1282. Next W-id: W-513. Runbook §1: §1.33 only (W-507's V42 checks; W-512 removes it).
Next step       : on "commit it": tick plan step 5, push api-collection (two requests deleted) first, commit on m1.25-runlog (PR #117), republish WL-A-2, YouTrack child for W-512 under WL-28; then the m1.26 release on the owner's word.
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
