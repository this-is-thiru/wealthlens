# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-466 built (D-1256): the retry copies a request in its stored form; runbook §1.26 (read-only count) added, its removal W-500. Awaiting "commit and push", then WL-A-2 republished.
Stage           : session 147 (2026-12-05): W-455c1 – W-455c2, W-464, W-465 and the W-464 ci fix closed; m1.22 merged, tagged and run on all three databases.
Last item commit: "taxplanning W-466: copy a retried trade's request in its stored form, so an imported or released held trade keeps its execution time — the copy dropped it; D-1256"
Branch / PR     : m1.22-runlog (from master 562a1efb); its PR holds the m1.22 run log. No other worktrees.
Current position: m1.22 on dev, staging, prod (v32). Next D-row: D-1257. Next W-id: W-501. Runbook §1: §1.26 pending (W-466, read-only, before and after the next release).
Next step       : on "pick next", plan W-467 (Phase 1, in order: the retry fingerprint leaves out segment, exchange and account type).
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength. OrbStack may be stopped: `orb start` before integration runs (DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock). Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Dumps *-pre-m1.22, *-pre-m1.19 and *-pre-w399 remain in ~/wealthlens-runs (personal data). W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # clean
git branch --show-current                       # m1.22-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
