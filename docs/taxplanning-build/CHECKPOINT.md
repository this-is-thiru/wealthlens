# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-088i3 — built (D-1205): charge-backs of the house-reinvestment exemption (RS-CG-CHARGEBACK, CG-CHARGEBACK-RESIDENTIAL-HOUSE); W-088i8 placed; uncommitted, awaiting the owner's word.
Stage           : session 140 (2026-12-04); branch w-225 = PR #111: W-224, W-105/106, W-089a, W-225, W-227, W-089a1, W-089a2, W-089a3 (D-1197 – D-1204).
Last item commit: "taxplanning W-089a3: fill ITR-1 D6 and ITR-2 11a with the computed relief u/s 89, …; D-1204"
Branch / PR     : w-225 → PR #111 (single PR rule: commit new items onto w-225). #109, #110 closed into it.
Current position: m1.19 on dev, staging, prod (v25). Next D-row: D-1206.
Next step       : (1) owner's word to commit and push W-088i3; (2) PR #111 run 47258362290 (5a41e773) — check; merge on the owner's word once green.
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
