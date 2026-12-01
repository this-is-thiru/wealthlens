# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : NONE (between items). Batch L (D-1149 – D-1151) committed and pushed on w-398c (PR #97); api-collection 1b6ccb6.
Stage           : READY_FOR_NEXT_ITEM
Last item commit: "taxplanning W-395e W-396d W-398e: point api-collection at 1b6ccb6 — every taxplanning route has a request (28 added); D-1149 – D-1151"
Branch / PR     : w-398c — PR #97 open (CI run 46666769928). PR #96 (m1.13-run-log) open separately — republish WL-A-2 after merging PR #96 + #97.
Current position: dev, staging, prod on m1.13 (Flyway v21). Rate cards: dev 40, staging 39, prod 39. Next D-row: D-1138.
Next step       : read circular 28/2016 when dropped (D-1138); suggest merging PR #97 once green; then pick the next item (W-389 (2), (4); W-395 (6); W-396 (4); W-398 (4); W-373/W-372 decisions). Next D-row: D-1152.
Rules learned   : V1 frozen — V1-only gaps go to W-416 (owner: "focus on v2"). Before fixing an admin operation, check it has not already run everywhere (then remove it). A done part also flips BACKLOG Status · → P and rewrites the last column.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-12-01 (session 134, batch L done)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # must be empty
git branch --show-current                       # w-398c
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
