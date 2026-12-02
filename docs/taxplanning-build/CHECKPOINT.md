# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-393c (D-1166; W-393 (1) done): committed and pushed onto PR #100.
Stage           : PUSHED — PR #100 → master; check #100's run on the W-393c commit (40e78dd9's run was green).
Last item commit: "taxplanning W-393c: validate every shipped pack as the app compiles it — PackValidator ran only in per-year build tests, so a new year would ship unchecked while the Javadoc said load; D-1166"
Branch / PR     : w-382f, PR #100 → master (11 commits: #99 + w-382f). Merging #100 also lands #99; #99 can then be closed.
Current position: m1.15 on dev, staging, prod (v22), all OK 2026-12-02. OrbStack running. Next D-row: D-1167.
Next step       : check #100's run on the W-393c commit; then "pick next". Owner merges #100 once green.
Rules learned   : V1 frozen — V1-only gaps go to W-416 (owner: "focus on v2"). Before fixing an admin operation, check it has not already run everywhere (then remove it). A done part also flips BACKLOG Status · → P and rewrites the last column.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-12-02 (session 136, W-393c committed)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # must be empty
git branch --show-current                       # w-382f (master once #99 and #100 merge)
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
