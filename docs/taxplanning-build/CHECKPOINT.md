# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : None in flight — W-478 closed (D-1266). Next up in Phase 1: W-479 (Removing a draft entry silently moves a link that names a later one).
Stage           : session 148 (2026-12-05): W-472 – W-478 (D-1260 – D-1266, V33) closed and pushed to m1.22-runlog.
Last item commit: "taxplanning W-478: XIRR reads each trade's recorded charge where the engine stands behind it, else the entered one, plus misc — imported trades left their charges out of the return; D-1266"
Branch / PR     : m1.22-runlog (from master 562a1efb); its PR (#114) holds the m1.22 run log. No other worktrees.
Current position: m1.22 on dev, staging, prod (v32; V33 ready in m1.22-runlog). Next D-row: D-1267. Next W-id: W-501. Runbook §1: §1.26 pending (W-466, read-only, before and after the next release).
Next step       : Check pipeline for W-478 commit on m1.22-runlog, then explain W-479 (Phase 1, first row in BACKLOG.md), probe first, set board E, update CHECKPOINT.md, STOP for approval.
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength. OrbStack may be stopped: `orb start` before integration runs (DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock). Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Dumps *-pre-m1.22, *-pre-m1.19 and *-pre-w399 remain in ~/wealthlens-runs (personal data). W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # clean (or only untracked .DS_Store)
git branch --show-current                       # m1.22-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
