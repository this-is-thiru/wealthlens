# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : batch W-389d (committed 5069eec9, pushed) + W-393d (rule data cites sources/, two plans leave the tree)
Stage           : W-393d BUILT, awaiting the owner's commit word (D-1171). Branch w-389d-393d pushed at 5069eec9; no PR yet.
Last item commit: "taxplanning W-389d: split TaxCalculator into TaxCalculator (runs), TaxLaw (the year's law and words), TaxOptimiser (prices) and ReturnFigures — one class held five reasons to change in 731 lines; every member moved word for word, java.util imported; D-1170"
Branch / PR     : w-389d-393d from master cd51454f (PR #101, the m1.16 run log, merged).
Current position: m1.16 on dev, staging, prod (v22). OrbStack running. Next D-row: D-1172. W-389, W-393 finished.
Next step       : on "commit it" commit W-393d's named paths; push; PR to master on the owner's word.
Rules learned   : V1 frozen — V1-only gaps go to W-416. Before fixing an admin operation, check it has not already run everywhere. A done part also flips BACKLOG Status and the last column. W-393d probe: INT-REFUND's re-point moves TY 2025-26 only (row said both).
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits. W-337j4 due 2026-12-05.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-12-02 (session 137, W-393d built)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # CHECKPOINT and the two plans only
git branch --show-current                       # w-389d-393d
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
