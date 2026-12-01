# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : NONE (between items). W-446 closed by record (D-1137), committed and pushed on branch w-398c.
Stage           : READY_FOR_NEXT_ITEM
Last item commit: "taxplanning W-446: close the negative-annual-value deduction by record — no circular or court rules on it, so the refusal stays and names no item; D-1137"
Branch / PR     : w-398c (from master 0d6ef356, m1.13). PR #96 (m1.13-run-log) open separately — republish WL-A-2 after merging PR #96 + w-398c.
Current position: dev, staging, prod on m1.13 (Flyway v21). Rate cards: dev 40, staging 39, prod 39. Next D-row: D-1138.
Next step       : pick the next item (or open PR for w-398c first). Next D-row: D-1138.
Rules learned   : V1 frozen — V1-only gaps go to W-416 (owner: "focus on v2"). Before fixing an admin operation, check it has not already run everywhere (then remove it). A done part also flips BACKLOG Status · → P and rewrites the last column.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-12-01 (session 134, W-446 done)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # must be empty
git branch --show-current                       # w-398c
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
