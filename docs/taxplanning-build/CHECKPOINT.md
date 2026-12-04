# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-089a2 planning — BLOCKED on a Gazette copy of Rules 1962 r.21A and Form No. 10E (owner asked for a source); s.89 and the 2019 – 2026 Acts read (sources/2026-12-03-arrears-relief.md rows 8, 9).
Stage           : session 140 (2026-12-04); branch w-225 = PR #111: W-224, W-105/106, W-089a, W-225, W-227, W-089a1 (D-1197 – D-1202).
Last item commit: "taxplanning W-089a1: relieve a gratuity, compensation on termination or commuted pension received in one sum …; D-1202"
Branch / PR     : w-225 → PR #111 (single PR rule: commit new items onto w-225). #109, #110 closed into it.
Current position: m1.19 on dev, staging, prod (v25). Next D-row: D-1203.
Next step       : (1) owner's word to commit the PR #111 gate fix (explanations notALine + computed-tax-t8-1.json fixture; run 47246249961 red on ExplanationCompilationTest, ComputedTaxJsonTest), then push and recheck; (2) W-089a2: owner pastes the ChatGPT share for r.21A / Form 10E, then plan; (3) merge PR #111 on the owner's word once green.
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
