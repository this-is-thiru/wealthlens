# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : none in progress; W-088g6 committed (D-1212).
Stage           : session 142 (2026-12-04) built W-088g6; m1.20 on dev/staging/prod (v26).
Last item commit: "taxplanning W-088g6: take a land sale's stamp-duty value as its consideration beyond the tolerance; D-1212"
Branch / PR     : m1.20-runlog (from master 1d07f937; single PR rule for next batch of items).
Current position: m1.20 on dev, staging, prod (v26). Next D-row: D-1213. W-088g6b placed (agreement-date limb).
Next step       : Owner picks next item: W-088g6b (needs Income-tax Rules 2026 / 1962 prescribed modes), W-088g7→g8, W-226, W-207, W-218, W-209/W-212, W-089d. Deploy of V27 pending (runbook §1.20). Waiting: W-208, W-418, W-113a, W-324, W-238e2, W-126d, W-131i, W-221a, W-351.
Housekeeping    : Release worktrees wealthlens-m1.19 and wealthlens-m1.20 on disk; delete ~/wealthlens-runs/*-pre-m1.20.dump once verified.
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows live in BACKLOG's "Hosting backlog — lowest priority", never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated (keep only the item's files, revert unrelated copy drift). Before placing an "intake" item, check the draft binding: DraftInputs holds EnteredFacts whole, so a new list is PATCH-enterable at once (W-088i8). DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength — new cases go in a new class. OrbStack may be stopped: `orb start` before integration runs. Relock bumps also move backend/src/test/resources/taxplanning/computed-tax-t8-1.json (ComputedTaxJsonTest). New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). V14-before-m1.10 cause unrecorded. Delete *-pre-w428c / *-pre-m1.20 dumps & .env.pre-w428c. W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # clean, or CHECKPOINT only
git branch --show-current                       # m1.20-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
