# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-382f (W-382 (5), PROVISIONAL removed; W-382 finished), D-1153 — built, UNCOMMITTED on branch w-382f (from m1.15-run-log, PR #99 open).
Stage           : BUILT, awaiting "commit and push" (api-collection commit first, then the repo with the pointer bump).
Last item commit: "taxplanning W-449: hold three database connections in every environment, set once in application.yaml — dev's 20 slots ran out during m1.14's checks; D-1152"
Branch / PR     : w-382f on top of m1.15-run-log (c373ef4a, PR #99). PR for w-382f after #99 merges, or onto it.
Current position: m1.15 on dev, staging, prod (v22), all OK 2026-12-02. user_charges empty on all three (found by the W-382 count, not placed). Next D-row: D-1154.
Next step       : owner reviews W-382f; on "commit and push": commit api-collection (2 docs), push it; commit the repo (named paths + gitlink), push; republish WL-A-2 + read back.
Rules learned   : V1 frozen — V1-only gaps go to W-416 (owner: "focus on v2"). Before fixing an admin operation, check it has not already run everywhere (then remove it). A done part also flips BACKLOG Status · → P and rewrites the last column.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-12-02 (session 135, W-382f built)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # must be empty
git branch --show-current                       # master (or m1.14-run-log)
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
