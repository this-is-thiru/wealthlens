# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : NONE. Merging PR #97 (w-398c) after PR #96 (m1.13 run log, merged 336098f4); then tag m1.14 and the deploy script.
Stage           : READY_FOR_NEXT_ITEM
Last item commit: "taxplanning W-395e W-396d W-398e: point api-collection at 1b6ccb6 — every taxplanning route has a request (28 added); D-1149 – D-1151"
Branch / PR     : w-398c — PR #97 (master merged in to resolve the runbook and CHECKPOINT conflicts with #96).
Current position: dev, staging, prod on m1.13 (Flyway v21). m1.14 carries §1.13 (V22). Rate cards: dev 40, staging 39, prod 39. Next D-row: D-1152.
Next step       : merge PR #97, tag m1.14, build the jar, write ~/wealthlens-runs/deploy-m1.14.sh; the owner runs it per env; then log the runs + republish WL-A-2.
Rules learned   : V1 frozen — V1-only gaps go to W-416 (owner: "focus on v2"). Before fixing an admin operation, check it has not already run everywhere (then remove it). A done part also flips BACKLOG Status · → P and rewrites the last column.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-12-01 (session 134, merging for m1.14)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # must be empty
git branch --show-current                       # w-398c
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
