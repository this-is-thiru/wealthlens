# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-398f (D-1160; W-398 finished) and W-380d (D-1161) committed and pushed on w-382f.
Stage           : DONE; PR #99 green, awaiting the owner's merge; PR #100 (w-382f onto m1.15-run-log) opened.
Last item commit: "taxplanning W-380d: close W-380 (7) by record — the login id is text in PostgreSQL and the move wrote each ObjectId as its hex; D-1161"
Branch / PR     : w-382f (PR #100, base m1.15-run-log) on top of m1.15-run-log (c373ef4a, PR #99). Retarget #100 to master once #99 merges.
Current position: m1.15 on dev, staging, prod (v22), all OK 2026-12-02. Gazette copies 271092/271439 in the scratchpad (gazette-dl), measurement only. Next D-row: D-1162.
Next step       : owner merges #99; retarget #100 to master (cicd.yaml runs only for PRs to master, so #100 has no pipeline until then), check its pipeline; next items from BACKLOG.
Rules learned   : V1 frozen — V1-only gaps go to W-416 (owner: "focus on v2"). Before fixing an admin operation, check it has not already run everywhere (then remove it). A done part also flips BACKLOG Status · → P and rewrites the last column.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-12-02 (session 136, PR #100 opened)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # must be empty
git branch --show-current                       # w-382f (master once #99 and #100 merge)
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
