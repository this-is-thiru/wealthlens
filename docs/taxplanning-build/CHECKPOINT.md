# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-373 (insurance: build or remove); hosting rows W-374 – W-380 parked (D-1172, uncommitted)
Stage           : W-373 BUILT, awaiting the owner's commit word (D-1172 parking, D-1173). PR #102 open.
Last item commit: "taxplanning W-393d: cite sources/ from rule data and remove plans/W-112b.md and plans/W-078f.md — INT-REFUND, SEC-INTEREST-REFUND and DED-DONATION-UNREPORTED cited plans of finished items; W-112b's law table moves to sources/2026-11-14-refund-interest.md; relock 2025-26.law.134, TY 2025-26 only; D-1171"
Branch / PR     : w-389d-393d from master cd51454f (PR #101, the m1.16 run log, merged).
Current position: m1.16 on dev, staging, prod (v22); next release carries V23. OrbStack running. Next D-row: D-1174.
Next step       : on "commit it" commit W-373 named paths on w-389d-393d (joins PR #102), republish WL-A-2 (runbook §1.14 added); the owner runs §1.14's precheck on every DB before the next release.
Rules learned   : V1 frozen — V1-only gaps go to W-416. Before fixing an admin operation, check it has not already run everywhere. A done part also flips BACKLOG Status and the last column. W-393d probe: INT-REFUND's re-point moves TY 2025-26 only (row said both).
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits. W-337j4 due 2026-12-05.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-12-02 (session 137, W-373 built)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # CHECKPOINT and the two plans only
git branch --show-current                       # w-389d-393d
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
