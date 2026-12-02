# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : m1.16 deployed — dev, staging, prod OK 2026-12-02 (v22, pool 3, sign-in 200); run log on branch m1.16-runlog, uncommitted.
Stage           : RUN LOG COMMITTED + PUSHED on m1.16-runlog; PR to master opened; WL-A-2 republished.
Last item commit: "taxplanning W-372: serve only the upload form and its columns, both the upload's own list — the form, /fields and the upload disagreed, a sample shipping label was public, xlsx went as xls, helper and portfolio formed a cycle; point api-collection at a187ce9; D-1169"
Branch / PR     : m1.16-runlog from master 7f78cf08 (w-382f merged as PR #100).
Current position: m1.16 on dev, staging, prod (v22), all OK 2026-12-02. OrbStack running. Next D-row: D-1170.
Next step       : owner merges the run-log PR; then "pick next" (branch from master).
Rules learned   : V1 frozen — V1-only gaps go to W-416 (owner: "focus on v2"). Before fixing an admin operation, check it has not already run everywhere (then remove it). A done part also flips BACKLOG Status · → P and rewrites the last column.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-12-02 (session 136, m1.16 tagged)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # must be empty
git branch --show-current                       # w-382f (master once #99 and #100 merge)
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
