# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : none in progress. Batch D DONE: W-386h, W-381c, W-388e (D-1112 – D-1114), pushed on bonds-charges-privacy-rebuilds (PR #95). Plan: plans/W-386h.md.
Stage           : batch D pushed; check the PR #95 run for it. PR #95 was green on ba38489e (run 46345049932). New row W-445.
Last item commit: "taxplanning W-388e: read a user's breach notices in one query — noticesFor read each notice by id, one query per notice; D-1114"
Branch / PR     : bonds-charges-privacy-rebuilds → PR #95 into master; head 83e82c8a's amend (W-388b, batches A – D, the W-385d erratum on top of the nine items). Green on ba38489e — check the run for batch D.
Current position: dev, staging, prod on m1.12 (Flyway v18). PR #95 brings V19 (§1.10), V20 (§1.11), V21 (§1.12). Next D-row: D-1115.
Next step       : 1) gh pr checks 95 for batch D — green → owner merges; red → fix. 2) later: rulings W-382 (6) / W-385 (6) / W-388 (6) lists; W-382 (5) after its count; W-386 (8) + W-388 (5); W-385 (8); W-381 (4); W-445; api-collection parts. Next D-row: D-1115.
Rules learned   : V1 frozen — V1-only gaps go to W-416 (owner: "focus on v2"). Before fixing an admin operation, check it has not already run everywhere (then remove it). A done part also flips BACKLOG Status · → P and rewrites the last column.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-11-30 (session 132)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning' -1      # must name the wrap-up commit or "Last item commit"
git status --short                              # must be empty
git branch --show-current                       # bonds-charges-privacy-rebuilds
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
