# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : none in progress. Batch C DONE: W-385e, W-386g, W-444, W-388d, W-443 (D-1106 – D-1110), pushed on bonds-charges-privacy-rebuilds (PR #95).
Stage           : W-385d erratum pushed (D-1111); check the PR #95 run for it. Still open: W-386 (9) (D-1101).
Last item commit: "taxplanning W-385d: drop the test of the removed date default — it pinned the default the item removed and turned PR #95's gate red; D-1111"
Branch / PR     : bonds-charges-privacy-rebuilds → PR #95 into master; head 5f54152b (W-388b, batches A – C, the W-385d erratum on top of the nine items). Gate was red on a05c4ff3 — check the run for 5f54152b.
Current position: dev, staging, prod on m1.12 (Flyway v18). PR #95 brings V19 (§1.10), V20 (§1.11), V21 (§1.12). Next D-row: D-1112.
Next step       : 1) gh pr checks 95 — green → owner merges; red → fix. 2) owner answers W-386 (9). 3) next: rulings W-382 (6) / W-385 (6) / W-388 (6); W-382 (5) after its data count; W-385 (8) erase answer; W-386 (8) / W-388 (5) constraints; api-collection parts; W-381 (4)/(6). Before any commit: grep src/test for every changed method. Next D-row: D-1112.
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
