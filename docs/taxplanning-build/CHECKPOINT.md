# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : none in progress; working tree clean.
Stage           : session 141 (2026-12-04); W-088i7 closed (D-1210) and pushed on branch w-225 (PR #111), completing the W-088i6→i4→i7 chain.
Last item commit: "taxplanning W-088i7: move construction window start into ExemptReinvestment rule data; D-1210"
Branch / PR     : w-225 → PR #111 (single PR rule: commit new items onto w-225; merge only on owner's word).
Current position: m1.19 on dev, staging, prod (v25; next deploy adds V26). Next D-row: D-1211.
Next step       : (1) Fix 1-line CI failure on PR #111 from W-088i4: FlywaySchemaBaselineIntegrationTest:34 needs "trade outcome property kind" (V26) appended, then check CI green. (2) Owner picks next: W-088g6→g7→g8, W-226, W-207, W-218, W-209/W-212, W-089d. Waiting: W-208 (segments), W-418 (broker statement), W-113a, W-324, W-238e2, W-126d, W-131i, W-221a, W-351.
Housekeeping    : 2026-12-03 local cleanup — merged/feature branches and old release worktrees removed (only wealthlens-m1.19 kept for redeploys).
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows live in BACKLOG's "Hosting backlog — lowest priority", never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated (keep only the item's files, revert unrelated copy drift). Before placing an "intake" item, check the draft binding: DraftInputs holds EnteredFacts whole, so a new list is PATCH-enterable at once (W-088i8). DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength — new cases go in a new class. OrbStack may be stopped: `orb start` before integration runs. Relock bumps also move backend/src/test/resources/taxplanning/computed-tax-t8-1.json (ComputedTaxJsonTest). New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # clean, or CHECKPOINT only
git branch --show-current                       # w-225
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
