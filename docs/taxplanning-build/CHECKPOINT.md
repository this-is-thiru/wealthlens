# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : NONE (between items). m1.13 DEPLOYED on dev, staging, prod (2026-11-30, v21, all OK). Runbook run log + §1.10/§1.12 removal + §1.11 cut committed on m1.13-run-log and WL-A-2 republished.
Stage           : READY_FOR_NEXT_ITEM
Last item commit: "taxplanning: log the m1.13 start on dev, staging and prod and remove §1.10/§1.12 — V19–V21 applied and checked, §1.11's start steps cut"
Branch / PR     : m1.13-run-log (from master 0d6ef356, m1.13). Next feature work on a new branch from master once merged.
Current position: dev, staging, prod on m1.13 (Flyway v21). Rate cards: dev 40, staging 39, prod 39. Next D-row: D-1133.
Next step       : pick next item on a new branch from master: W-398 (3); indexes; W-447; rulings W-382 (6) / W-385 (6) / W-388 (6); W-446. Next D-row: D-1133.
Rules learned   : V1 frozen — V1-only gaps go to W-416 (owner: "focus on v2"). Before fixing an admin operation, check it has not already run everywhere (then remove it). A done part also flips BACKLOG Status · → P and rewrites the last column.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-11-30 (session 133, m1.13 runbook logged)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning' -1      # must name the wrap-up commit or "Last item commit"
git status --short                              # must be empty
git branch --show-current                       # m1.13-run-log (or master after PR merge)
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
