# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : none open — session 138 finished W-356, W-214, W-215, W-219, W-220, W-221 (D-1174 – D-1180); m1.17 deployed OK on all three. Session paused (owner, 2026-12-03: session limit, Mac shut down).
Stage           : session 138 paused — everything committed and pushed; PR #103 (m1.17 run log, branch m1.17-runlog) open, WL-A-2 republished.
Last item commit: "taxplanning W-221: apply a corrected shipped rate card to a seeded database by code, and refuse publishing a stored code — the seed never overwrites a stored card and a republish answered 500; runbook §3; W-221a placed; D-1180"
Branch / PR     : m1.17-runlog from master c252da38 (PR #102 merged); tag m1.17; jar in ../wealthlens-m1.17.
Current position: m1.17 on dev, staging, prod (v24, pool 3, sign-in 200; dev 40 rate cards, staging and prod 39). Next D-row: D-1181.
Next step       : (1) check PR #103's checks; owner merges it; (2) W-355 — owner drops the holdings exports (Zerodha Console, Coin, Upstox, Fyers) into ~/wealthlens-runs/rules_in (moved from /private/tmp, which a reboot clears) with C1 – C4 answers, then write Part 2 (plans/W-355.md); (3) owner picks the next item (W-221a placed; W-224, W-105/106 candidates).
Rules learned   : V1 frozen — V1-only gaps go to W-416. Before fixing an admin operation, check it has not already run everywhere. A done part also flips BACKLOG Status and the last column. corporate cannot import brokercharges (cycle): cross-table moves go through portfolio.
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits. W-337j4 due 2026-12-05.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
Updated         : 2026-12-03 (session 138)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must name "Last item commit"
git status --short                              # CHECKPOINT and the two plans only
git branch --show-current                       # w-389d-393d
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
