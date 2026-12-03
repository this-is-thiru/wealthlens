# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-416c done (D-1193): V1 removed; PR open from w-416c.
Stage           : session 139 — PR #106 merged 49533363; W-416c built, focused unit + 13 integration classes green.
Last item commit: "taxplanning W-416c: remove the V1 trade flow — one flow, V2, for the route, uploads, imports, redrive and held trades; D-1193"
Branch / PR     : w-416c from master 49533363; tag m1.18; jar in ../wealthlens-m1.18.
Current position: m1.18 on dev, staging, prod (v25). Next D-row: D-1196.
Next step       : (1) D-1194 / D-1195 pushed onto PR #107, WL-A-2 republished; (2) owner: merge #107 when green; m1.19 with §1.16 on every DB first; (3) nothing else open is unblocked.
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
