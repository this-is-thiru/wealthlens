# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-356b (C4a) — plan next; W-356a committed and pushed (D-1174). W-355 paused until the evening. PR #102 open (now also carries W-356a).
Stage           : session 138 — W-356a DONE (committed, pushed); W-356b stage 1.
Last item commit: "taxplanning W-356a: record a symbol rename and apply it to every row of the old code — a later sale or import under the new code found no lot; D-1174"
Branch / PR     : w-389d-393d from master cd51454f; PR #102 green (run 46936441377 on 790c5ad9).
Current position: m1.16 on dev, staging, prod (v22); next release carries V23. OrbStack running. Next D-row: D-1175.
Next step       : (1) check PR #102's pipeline for the W-356a push; (2) write plans/W-356.md's W-356b part (C4a: refuse a trade under a retired code, naming the new one); (3) owner merges #102; (4) runbook §1.14 precheck before the next release; (5) evening: W-355 — owner drops samples into /private/tmp/claude-501/-Users-pthirumalayadav-IdeaProjects-wealthlens/08201d2b-444c-4c65-86fb-487f382dfe23/scratchpad/rules_in, write Part 2.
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
