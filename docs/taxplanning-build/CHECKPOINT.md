# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : None in flight — W-476 closed (D-1264). Next up in Phase 1: W-477 (a broker import counts a row held behind a corporate action as recorded, W-351a A-17).
Stage           : session 148 (2026-12-05): W-472 – W-476 (D-1260 – D-1264, V33) closed and pushed to m1.22-runlog.
Last item commit: "taxplanning W-476: record each demerger allotment as a processed BUY transaction linked to the new lot, and exclude non-cash demerger splits from XIRR outflows; D-1264"
Branch / PR     : m1.22-runlog (from master 562a1efb); its PR (#114) holds the m1.22 run log. No other worktrees.
Current position: m1.22 on dev, staging, prod (v32; V33 ready in m1.22-runlog). Next D-row: D-1265. Next W-id: W-501. Runbook §1: §1.26 pending (W-466, read-only, before and after the next release).
Next step       : Check pipeline for W-476 commit on m1.22-runlog, then explain W-477 (Phase 1, first row in BACKLOG.md: BrokerTradebookImport.recordRow counts CA-held rows as RECORDED), probe first, set board E, update CHECKPOINT.md, STOP for approval.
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
