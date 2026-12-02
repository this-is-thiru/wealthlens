# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-380e (D-1165; W-380 (5) done) + the W-403 pin fix: committed and pushed onto PR #100; api-collection 99903a0 pushed.
Stage           : PUSHED — PR #100 → master; check #100's run on the W-380e commit (run 46912948981 on W-403 was red on the pin).
Last item commit: "taxplanning W-380e: answer token_type, and registration and a password change by status alone — auth spelt one field camelCase and echoed the email as text; match computedAt without milliseconds, red since W-403; point api-collection at 99903a0; D-1165"
Branch / PR     : w-382f, PR #100 → master (11 commits: #99 + w-382f). Merging #100 also lands #99; #99 can then be closed.
Current position: m1.15 on dev, staging, prod (v22), all OK 2026-12-02. OrbStack running. Next D-row: D-1166.
Next step       : check #100's run on the W-380e commit; then "pick next". Owner merges #100 once green.
Rules learned   : V1 frozen — V1-only gaps go to W-416 (owner: "focus on v2"). Before fixing an admin operation, check it has not already run everywhere (then remove it). A done part also flips BACKLOG Status · → P and rewrites the last column.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-12-02 (session 136, W-380e committed)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # must be empty
git branch --show-current                       # w-382f (master once #99 and #100 merge)
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
