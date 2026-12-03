# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-217 closed (D-1189); W-416c waits on runbook §1.16 reading 0 everywhere.
Stage           : session 139 — D-1189 committed and pushed to w-355a (PR #104, green at d83b1653); check the pipeline.
Last item commit: "taxplanning W-217: close the api-collection pointer row — the commit it named is on origin/main, as is the pointer now; D-1189"
Branch / PR     : w-355a from master 05d86113; tag m1.17; jar in ../wealthlens-m1.17.
Current position: m1.17 on dev, staging, prod (v24, pool 3, sign-in 200; dev 40 rate cards, staging and prod 39). Next D-row: D-1190.
Next step       : (1) owner merges #104; owner runs runbook §1.16 on dev, staging, prod; (2) W-416c once §1.16 reads 0 everywhere; W-399 plan if the owner wants it; (3) 2026-12-05: owner deletes the Atlas clusters (W-337j4).
Rules learned   : V1 frozen — V1-only gaps go to W-416. Before fixing an admin operation, check it has not already run everywhere. A done part also flips BACKLOG Status and the last column. corporate cannot import brokercharges (cycle): cross-table moves go through portfolio.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits. W-337j4 due 2026-12-05.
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
