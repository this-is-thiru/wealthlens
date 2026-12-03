# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-214 / W-215 / W-219 / W-220 batch built and green (D-1176 – D-1179), uncommitted — waiting on "commit". W-355 paused until the evening. PR #102 open.
Stage           : session 138 — batch built; four commits planned (W-215 + W-220 docs, W-214, W-219); runbook §1.15 added → republish WL-A-2 after the commit.
Last item commit: "taxplanning W-356b: refuse a trade under a code a recorded rename retired, naming the new code — a trade under the old code would be left behind alone; W-356 finished; D-1175"
Branch / PR     : w-389d-393d from master cd51454f; PR #102 green (run 46936441377 on 790c5ad9).
Current position: m1.16 on dev, staging, prod (v22); next release carries V23 and V24 (prechecks §1.14, §1.15). OrbStack running. Next D-row: D-1180.
Next step       : (1) check PR #102's pipeline for the W-356b push (47029616891 was green on 835bd00b); (2) owner merges #102; (3) runbook §1.14 precheck before the next release; (4) evening: W-355 — owner drops samples into /private/tmp/claude-501/-Users-pthirumalayadav-IdeaProjects-wealthlens/08201d2b-444c-4c65-86fb-487f382dfe23/scratchpad/rules_in, write Part 2; (5) owner picks the next item.
Rules learned   : V1 frozen — V1-only gaps go to W-416. Before fixing an admin operation, check it has not already run everywhere. A done part also flips BACKLOG Status and the last column. corporate cannot import brokercharges (cycle): cross-table moves go through portfolio.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits. W-337j4 due 2026-12-05.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-12-03 (session 138)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # CHECKPOINT and the two plans only
git branch --show-current                       # w-389d-393d
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
