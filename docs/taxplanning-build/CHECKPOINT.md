# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : none in progress. Batch B DONE: W-386f, W-382d, W-385d (D-1103 – D-1105), pushed on bonds-charges-privacy-rebuilds (PR #95). Batch A (D-1100 – D-1102), W-388b (D-1099) done.
Stage           : pushed; check the PR #95 run. Open question to the owner: place W-386 (9) — updateProfitAndLoss(…, precomputed)'s @param contradicts recordCharge (empty Optional prices the trade), names null and a "shadow record" (D-1101).
Last item commit: "taxplanning W-385d: drop recordTransaction's default date — every caller refuses a dateless trade first, so it was dead; D-1105"
Branch / PR     : bonds-charges-privacy-rebuilds → PR #95 into master, green at a32162d2 (run 46289900405), MERGEABLE — owner to merge. W-388b not yet on any branch.
Current position: dev, staging, prod on m1.12 (Flyway v18). PR #95 brings V19 (§1.10), V20 (§1.11), V21 (§1.12). Next D-row: D-1100.
Next step       : 1) gh pr checks 95 — green → owner merges; red → fix. 2) owner answers W-386 (9). 3) owner picks next: rulings W-382 (6) / W-385 (6) / W-388 (6); W-382 (5) after its data count; W-385 (8)/(9), W-386 (8), W-388 (5)/(7)/(9), W-381 (4)/(6), W-382 (8), W-443. Next D-row: D-1106.
Rules learned   : V1 frozen — V1-only gaps go to W-416 (owner: "focus on v2"). Before fixing an admin operation, check it has not already run everywhere (then remove it). A done part also flips BACKLOG Status · → P and rewrites the last column.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-11-30 (session 132)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning' -1      # must name the wrap-up commit or "Last item commit"
git status --short                              # must be empty
git branch --show-current                       # bonds-charges-privacy-rebuilds
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
