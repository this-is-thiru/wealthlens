# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : NONE (between items). Batch J (D-1139 – D-1141) committed and pushed: api-collection 2af94ca, pointer bump on w-398c (PR #97).
Stage           : READY_FOR_NEXT_ITEM
Last item commit: "taxplanning W-382e W-385g W-388g: point api-collection at 2af94ca — every brokercharges, portfolio and privacy route has a request (26 added); W-385 and W-388 finished; D-1139 – D-1141"
Branch / PR     : w-398c — PR #97 open (CI run 46666769928). PR #96 (m1.13-run-log) open separately — republish WL-A-2 after merging PR #96 + #97.
Current position: dev, staging, prod on m1.13 (Flyway v21). Rate cards: dev 40, staging 39, prod 39. Next D-row: D-1138.
Next step       : read circular 28/2016 when dropped (REPORTED → READ in D-1138 + sources note); then pick the next item (W-382 (5) waits on the owner's count; W-337j4 due 2026-12-05). Next D-row: D-1142.
Rules learned   : V1 frozen — V1-only gaps go to W-416 (owner: "focus on v2"). Before fixing an admin operation, check it has not already run everywhere (then remove it). A done part also flips BACKLOG Status · → P and rewrites the last column.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-12-01 (session 134, batch J done)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # must be empty
git branch --show-current                       # w-398c
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
