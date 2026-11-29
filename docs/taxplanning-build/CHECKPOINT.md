# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-437b (P) — a sovereign gold bond's sale or redemption. DONE (D-1087), committed on branch w-437b (off w-337) and pushed; w-337 unchanged.
Stage           : 6 (DONE). Owner: "commit it and push", on a branch of its own. WL-A-2 republished (runbook §1.10).
Last item commit: "taxplanning W-437b: compute a sovereign gold bond's sale or redemption instead of refusing it — no RS-CG-TERM row matched GOLD_BOND, so a draft holding one was refused; D-1087"
Current position: dev, staging, prod on m1.12 (91066eb7, Flyway v18). W-437b (V19) not deployed; runbook §1.10 waits for its release. Next D-row: D-1088.
Next step       : owner: merge w-437b into w-337 (PR, as #90/#92) when the pipeline is green; then W-437c, W-440 Fyers sample; W-337j4 from 2026-12-05.
Verified        : see D-1087 (local unit 1011/0, integration 7/0; full tiers on the pipeline).
Flags for owner : Machine runs hot: Maven under nice -n 19, single classes only. Two sessions in one folder clash. V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $. citation-baseline.json may only shrink; content text holds no figures (SC-2).
  Jars: m1.11 ../wealthlens-m1.11-pg/backend/target. env files ~/wealthlens-runs/{dev,staging,prod}.env (600).
Updated         : 2026-11-29 (session 131)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must equal "Last item commit"
git status --short                              # must show only the W-437b files of "Files touched"
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
