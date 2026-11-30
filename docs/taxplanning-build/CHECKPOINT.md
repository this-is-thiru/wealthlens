# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : none in progress. Batch I DONE: W-396a, W-397b, W-398b, W-396b, W-390a (D-1128 – D-1132), pushed on bonds-charges-privacy-rebuilds (PR #95); W-447 placed.
Stage           : batch I pushed; check the PR #95 run for it.
Last item commit: "taxengine W-390a: drop \"so far\" from two node Javadoc lists — each lists all there is; D-1132"
Branch / PR     : bonds-charges-privacy-rebuilds → PR #95 into master; head = the W-390a commit. Green on 907ed2c8 (batch H) — check the run for batch I.
Current position: dev, staging, prod on m1.12 (Flyway v18). PR #95 brings V19 (§1.10), V20 (§1.11), V21 (§1.12). Next D-row: D-1121.
Next step       : 1) gh pr checks 95 for batch I — green → owner merges; red → fix. 2) later: W-398 (3) Gazette stop (design); W-398 (2) + W-395 (8) indexes (deploy item); W-447 (relock); rulings W-382 (6) / W-385 (6) / W-388 (6); W-382 (5) count; W-446; W-390 (1) order. Next D-row: D-1133.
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
