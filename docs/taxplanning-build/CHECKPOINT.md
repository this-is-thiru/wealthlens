# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : release m1.26 prepared: PR #117 merged (66669eaa), tag m1.26 pushed, jar built in ../wealthlens-m1.26.
Stage           : session 152 (2026-12-07): m1.26 deployed and logged on dev, staging, prod; run log uncommitted on m1.26-runlog.
Last item commit: "taxplanning W-481: hold one active profile per account holder with a unique index, and answer a profile save's integrity failure for what it is — the read before the write let two saves at once both pass, and every refusal read as a taken PAN; D-1296"
Branch / PR     : m1.26-runlog (from master 66669eaa), no PR yet. Worktree ../wealthlens-m1.26 at tag m1.26.
Current position: m1.26 on dev, staging, prod (v43: V42 W-507, V43 W-481). Next D-row: D-1297. Next W-id: W-521. Runbook §1: §1.33 – §1.37.
Next step       : on the owner's word, commit the run log and CHECKPOINT on m1.26-runlog and republish WL-A-2; then W-512, W-515 – W-518, W-520 remove §1.33 – §1.37 (each now logged on every database).
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength (1,500 now). Integration fixtures name holders via AbstractIntegrationTest.ownHolderId/holderId. OrbStack may be stopped: `orb start` before integration runs (DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock). Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Dumps *-pre-m1.22, *-pre-m1.19 and *-pre-w399 remain in ~/wealthlens-runs (personal data). W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # clean (or only untracked .DS_Store)
git branch --show-current                       # m1.26-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.