# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-505a committed and pushed (D-1276, V40, runbook §1.31), WL-A-2 republished; W-507 placed (WL-52).
Stage           : session 148 (2026-12-05): W-472 – W-479, W-501 (D-1260 – D-1268, V33) closed and pushed to m1.22-runlog.
Last item commit: "taxplanning W-505a: keep profit and loss per account holder and year — the account type filed a sale as SELF or OUTSOURCED, so one row mixed people; V40; runbook §1.31; D-1276"
Branch / PR     : m1.22-runlog (from master 562a1efb); its PR (#114) holds the m1.22 run log. No other worktrees.
Current position: m1.22 on dev, staging, prod (v32; V33 ready in m1.22-runlog). Next D-row: D-1277. Next W-id: W-508. Runbook §1: §1.26 pending (W-466, read-only, before and after the next release); §1.27 pending (W-501, read-only, after the next release); §1.28 pending (W-482, read-only, after the next release); §1.30 pending (W-502a + W-502b, replacing W-485's §1.29: count and precheck before, check, merge and name holders right after the next release).
Next step       : check the pipeline run for W-505a (no waiting); then "next" → probe and plan W-505b (the account type goes, with W-506). The holder release (W-485 – W-505b) deploys after W-505b.
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength (1,500 now). Integration fixtures name holders via AbstractIntegrationTest.ownHolderId/holderId. OrbStack may be stopped: `orb start` before integration runs (DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock). Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Dumps *-pre-m1.22, *-pre-m1.19 and *-pre-w399 remain in ~/wealthlens-runs (personal data). W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # clean (or only untracked .DS_Store)
git branch --show-current                       # m1.22-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
