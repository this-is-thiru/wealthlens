# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-105 / W-106 closed unbuilt (D-1198); W-224 done (D-1197).
Stage           : session 139 — branch w-224 from m1.19-runlog (PR #108 green, unmerged); upload tests 5/5.
Last item commit: "taxplanning W-416c: remove the V1 trade flow — one flow, V2, for the route, uploads, imports, redrive and held trades; D-1193"
Branch / PR     : w-224 (on m1.19-runlog 3f5e447d); tag m1.19.
Current position: m1.19 on dev, staging, prod (v25). Next D-row: D-1199.
Next step       : (1) owner: "commit and push" D-1198 onto PR #109, merge #109 when green; (2) nothing open is unblocked — every · row waits on an input, W-208 left as is by the owner.
Rules learned   : V1 frozen — V1-only gaps go to W-416. Before fixing an admin operation, check it has not already run everywhere. A done part also flips BACKLOG Status and the last column. corporate cannot import brokercharges (cycle): cross-table moves go through portfolio.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-12-03 (session 139)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # clean, or CHECKPOINT only
git branch --show-current                       # w-355a
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
