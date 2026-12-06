# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-502b committed and pushed (D-1274, V38 – V39, runbook §1.30 amended), WL-A-2 republished. W-506 placed after W-505.
Stage           : session 148 (2026-12-05): W-472 – W-479, W-501 (D-1260 – D-1268, V33) closed and pushed to m1.22-runlog.
Last item commit: "taxplanning W-502b: keep an account holder's name only in the register, dropped from the seven tables — a rename rewrote every row and a stale copy could disagree with the register; V38 – V39; runbook §1.30; D-1274"
Branch / PR     : m1.22-runlog (from master 562a1efb); its PR (#114) holds the m1.22 run log. No other worktrees.
Current position: m1.22 on dev, staging, prod (v32; V33 ready in m1.22-runlog). Next D-row: D-1275. Next W-id: W-507. Runbook §1: §1.26 pending (W-466, read-only, before and after the next release); §1.27 pending (W-501, read-only, after the next release); §1.28 pending (W-482, read-only, after the next release); §1.30 pending (W-502a + W-502b, replacing W-485's §1.29: count and precheck before, check, merge and name holders right after the next release).
Next step       : owner rules on the pipeline red since W-502a (run 47556870587: 10 classes — fixtures without a holder id or an AccountHolders mock, stale index/table lists); then "next" → probe and plan W-505.
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength (1,500 now). Integration fixtures name holders via AbstractIntegrationTest.ownHolderId/holderId. OrbStack may be stopped: `orb start` before integration runs (DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock). Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : Pipeline red since W-502a (see Next step). Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Dumps *-pre-m1.22, *-pre-m1.19 and *-pre-w399 remain in ~/wealthlens-runs (personal data). W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # clean (or only untracked .DS_Store)
git branch --show-current                       # m1.22-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
