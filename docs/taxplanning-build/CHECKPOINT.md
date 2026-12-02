# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-382f 4e93492c + api 627ce06, W-450 placed 5e43efef — pushed (w-382f); W-450 closed by record (D-1155), UNCOMMITTED.
Stage           : W-450 close-out awaiting "commit and push"; PR #99 open, then PR for w-382f.
Last item commit: "taxplanning W-449: hold three database connections in every environment, set once in application.yaml — dev's 20 slots ran out during m1.14's checks; D-1152"
Branch / PR     : w-382f on top of m1.15-run-log (c373ef4a, PR #99). PR for w-382f after #99 merges, or onto it.
Current position: m1.15 on dev, staging, prod (v22), all OK 2026-12-02. No trade since the move on any database. Next D-row: D-1156.
Next step       : owner: commit and push W-450 close-out (runbook → republish WL-A-2 + read back); after #99 merges open the w-382f PR; check both pipelines.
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
