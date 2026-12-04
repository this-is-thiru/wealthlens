# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : none in progress; working tree clean.
Stage           : session 141 (2026-12-04); W-088i6 closed (D-1208) and pushed on branch w-225 (PR #111), plus W-089e CI fixture fix (computed-tax-t8-1.json → law.140).
Last item commit: "taxplanning W-088i6: house-reinvestment exemption removes the statutory proportion from the indexed gain (2025 s.86(1)(i)+s.197(3), 1961 s.54F(1)(b)+s.112(1)(a)); D-1208"
Branch / PR     : w-225 → PR #111 (single PR rule: commit new items onto w-225; merge only on owner's word).
Current position: m1.19 on dev, staging, prod (v25). Next D-row: D-1209.
Next step       : (1) Check PR #111 CI run for W-088i6 + computed-tax-t8-1.json fix (fix if red; merge only on owner's word). (2) Owner picks next: W-088i4→i7, W-088g6→g7→g8, W-226, W-207, W-218, W-209/W-212, W-089d. Waiting: W-208 (segments), W-418 (broker statement), W-113a, W-324, W-238e2, W-126d, W-131i, W-221a, W-351.
Housekeeping    : 2026-12-03 local cleanup — merged/feature branches and old release worktrees removed (only wealthlens-m1.19 kept for redeploys).
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows live in BACKLOG's "Hosting backlog — lowest priority", never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated (keep only the item's files, revert unrelated copy drift). Before placing an "intake" item, check the draft binding: DraftInputs holds EnteredFacts whole, so a new list is PATCH-enterable at once (W-088i8). DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength — new cases go in a new class. OrbStack may be stopped: `orb start` before integration runs. Relock bumps also move backend/src/test/resources/taxplanning/computed-tax-t8-1.json (ComputedTaxJsonTest).
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # clean, or CHECKPOINT only
git branch --show-current                       # w-225
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
