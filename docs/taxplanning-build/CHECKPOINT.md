# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : m1.14 logged; W-449 (D-1152) merged in PR #98 (c1063419), tagged m1.15; jar in ../wealthlens-m1.15; ~/wealthlens-runs/deploy-m1.15.sh written (bash -n OK).
Stage           : RELEASING m1.15 (W-449).
Last item commit: "taxplanning W-449: hold three database connections in every environment, set once in application.yaml — dev's 20 slots ran out during m1.14's checks; D-1152"
Branch / PR     : master at c1063419 (m1.15). Run log goes on branch m1.15-run-log (from master); feature work on a new branch from master.
Current position: staging, prod on m1.14 (v22); dev at v22 schema, app m1.13 until its run. Rate cards: dev 40, staging 39, prod 39. Next D-row: D-1153.
Next step       : m1.15 on all three, 2026-12-02 (prod's CHECK was the count: Neon's proxy addresses differ per connection; diag showed 3). Run log + §1.13 removal UNCOMMITTED on m1.15-run-log; owner to approve commit and push, then republish WL-A-2 + read back.
Rules learned   : V1 frozen — V1-only gaps go to W-416 (owner: "focus on v2"). Before fixing an admin operation, check it has not already run everywhere (then remove it). A done part also flips BACKLOG Status · → P and rewrites the last column.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-12-02 (session 135, waiting on the owner's m1.15 runs)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # must be empty
git branch --show-current                       # master (or m1.14-run-log)
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
