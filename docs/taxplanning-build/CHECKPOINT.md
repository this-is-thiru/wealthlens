# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-089a1 planned and approved (C1a C2 C3 C4), NOT started — plans/W-089a1.md.
Stage           : session 139 ended 2026-12-03; branch w-225 = PR #111 (the only open PR): W-224, W-105/106, W-089a, W-225, W-227 (D-1197 – D-1201).
Last item commit: "portfolio W-227: leave property sales out of the performance metrics …; D-1201"
Branch / PR     : w-225 → PR #111 (single PR rule: commit new items onto w-225). #109, #110 closed into it.
Current position: m1.19 on dev, staging, prod (v25). Next D-row: D-1202.
Next step       : (1) check PR #111's pipeline; merge on the owner's word; (2) build W-089a1 per plan §3 – §5 (open: one rule set choosing by conditions, or one set per receipt kind — check the compiler's selection kinds first).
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
