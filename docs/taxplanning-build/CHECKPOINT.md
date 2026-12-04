# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-089a2 built (D-1203), not committed — TY 2025-26 relief rows (1961 s.89, Rules 1962 r.21A); W-089a3 placed (Form 10E / Form 39 reminder).
Stage           : session 140 (2026-12-04); branch w-225 = PR #111: W-224, W-105/106, W-089a, W-225, W-227, W-089a1 (D-1197 – D-1202).
Last item commit: "taxplanning W-089a1: list the s.157(2) bar as writing no explanation line …; D-1202" (then 8e384e41, the TradeCollisionRetry tests)
Branch / PR     : w-225 → PR #111 (single PR rule: commit new items onto w-225). #109, #110 closed into it.
Current position: m1.19 on dev, staging, prod (v25). Next D-row: D-1204.
Next step       : (1) owner's word to commit W-089a2 onto w-225 and push; (2) PR #111 — merge on the owner's word once green.
Housekeeping    : 2026-12-03 local cleanup — merged/feature branches and old release worktrees removed (only wealthlens-m1.19 kept for redeploys); w-224, w-089a deleted on GitHub too.
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows live in BACKLOG's "Hosting backlog — lowest priority", never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated (keep only the item's files, revert unrelated copy drift).
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. W-418 needs the broker statement.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # clean, or CHECKPOINT only
git branch --show-current                       # w-225
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
