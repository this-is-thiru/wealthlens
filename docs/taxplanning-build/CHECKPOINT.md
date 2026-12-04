# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : none in progress; W-088g6b committed (D-1215).
Stage           : session 143 (2026-12-04) built W-088g6b; W-088g8 committed (1fba507b) and pushed.
Last item commit: "taxplanning W-088g6b: take a land sale's stamp-duty value on the date of its agreement where part of the price was paid by then in a listed mode; D-1215"
Branch / PR     : m1.20-runlog (from master 1d07f937; single PR rule for next batch of items).
Current position: m1.20 on dev, staging, prod (v26). Next D-row: D-1216. V27–V30 pending deploy (runbook §1.20–§1.23). No PR open for m1.20-runlog, so no pipeline has run on W-088g6–g8 or g6b.
Next step       : Owner picks next item: W-226, W-207, W-218, W-209/W-212, W-089d; and whether to open a PR so the pipeline runs.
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
