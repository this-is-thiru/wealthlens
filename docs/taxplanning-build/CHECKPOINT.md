# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-355 broker reconciliation (plans/W-355.md part 1, uncommitted); PR #102 (W-389d, W-393d, W-373) open.
Stage           : PAUSED (session 137 end). W-355 part 1 written (plans/W-355.md); waiting on the owner: holdings exports (Zerodha Console, Coin, Upstox, Fyers) and C1 – C4.
Last item commit: "taxplanning W-373: remove the insurance module and drop its tables in V23 — nothing wrote or read them; the privacy notice loses its insurance part; runbook §1.14 prechecks 0 rows on every database; park hosting rows W-374 – W-380 (D-1172); D-1173"
Branch / PR     : w-389d-393d from master cd51454f (PR #101, the m1.16 run log, merged).
Current position: m1.16 on dev, staging, prod (v22); next release carries V23. OrbStack running. Next D-row: D-1174.
Next step       : (1) check PR #102 pipeline — NO run had started by 17:53, ~17 min after the PR opened; if none, push an empty-diff retrigger only on the owner's word or ask; (2) owner merges #102; (3) before the next release the owner runs runbook §1.14 precheck (0 | 0 insurance rows) on dev, staging, prod — release carries V23; (4) W-355: owner drops samples into a fresh scratchpad rules_in (open it in Finder), read them, write Part 2.
Rules learned   : V1 frozen — V1-only gaps go to W-416. Before fixing an admin operation, check it has not already run everywhere. A done part also flips BACKLOG Status and the last column. W-393d probe: INT-REFUND's re-point moves TY 2025-26 only (row said both).
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits. W-337j4 due 2026-12-05.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-12-02 (session 137, paused)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # CHECKPOINT and the two plans only
git branch --show-current                       # w-389d-393d
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
