# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : none in progress; working tree clean.
Stage           : session 141 (2026-12-04); W-089e closed (D-1207) and pushed on branch w-225 (PR #111).
Last item commit: "taxplanning W-089e: old-regime rebate excludes listed-equity LTCG via pack data (2025 s.156(1)+s.198(7), 1961 s.87A+s.112A(6)); D-1207"
Branch / PR     : w-225 → PR #111 (single PR rule: commit new items onto w-225; merge only on owner's word).
Current position: m1.19 on dev, staging, prod (v25). Next D-row: D-1208.
Next step       : (1) Check PR #111 CI run for W-089e (fix if red; merge only on owner's word). (2) Owner picks next: W-088i6→i4→i7 (~5–6 h), W-088g6→g7→g8 (~7–8 h), W-226 (~3 h), W-207 (1–2 h), W-218 (30–45 min), W-209/W-212 (2–3 h each), W-089d (a day+). Waiting: W-208 (segments), W-418 (broker statement), W-113a, W-324, W-238e2, W-126d, W-131i, W-221a, W-351.
Housekeeping    : 2026-12-03 local cleanup — merged/feature branches and old release worktrees removed (only wealthlens-m1.19 kept for redeploys).
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows live in BACKLOG's "Hosting backlog — lowest priority", never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated (keep only the item's files, revert unrelated copy drift). Before placing an "intake" item, check the draft binding: DraftInputs holds EnteredFacts whole, so a new list is PATCH-enterable at once (W-088i8). DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength — new cases go in a new class. OrbStack may be stopped: `orb start` before integration runs.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # clean, or CHECKPOINT only
git branch --show-current                       # w-225
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
