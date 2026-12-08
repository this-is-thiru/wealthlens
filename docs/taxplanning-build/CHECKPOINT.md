# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-522 done (D-1300). Next open: W-523 (needs S1 sourced), W-525 (needs S2, S3), W-524 after §1.39 is logged everywhere.
Stage           : session 153 (2026-12-08): W-522 committed and pushed; WL-A-2 republished.
Last item commit: "portfolio W-522: store the registry's ISIN on every security trade, lot and sale outcome, and refuse a trade the registry cannot name — the ISIN is the instrument's identity (D-1298) and no row carried one; D-1300"
Branch / PR     : m1.26-runlog (from master 66669eaa; run log a7efd33b), up to date with origin, no PR yet. Worktree ../wealthlens-m1.26 at tag m1.26.
Current position: m1.26 on dev, staging, prod (v43). Next D-row: D-1301. Next W-id: W-530. Runbook §1: only §1.3, §1.5, §1.11 (the owner's registers); next number §1.40; §1.38 is W-521's (removal W-528), §1.39 W-522's (removal W-529). Next Flyway: V46.
Next step       : owner's call: source S1 (W-523) or S2 – S3 (W-525), or another item. Deploy needs runbook §1.38's check and §1.39's list before the release, on each database.
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength (1,500 now). Integration fixtures name holders via AbstractIntegrationTest.ownHolderId/holderId. OrbStack may be stopped: `orb start` before integration runs (DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock). Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Dumps *-pre-m1.22, *-pre-m1.19 and *-pre-w399 remain in ~/wealthlens-runs (personal data). W-418 needs the broker statement. S1 – S3 (D-1298) need sources before W-523 and W-525.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # clean (or only untracked .DS_Store)
git branch --show-current                       # m1.26-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.