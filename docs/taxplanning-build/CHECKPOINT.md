# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-440 (P): a–c4, e1–e3 DONE (D-1053 – D-1067); api-collection "Broker Imports" e8a0a88. Only open: a Fyers sample with a buy.
Stage           : PAUSED end of session 128 (owner shut down). Everything committed and pushed on w-337 (4eed12cd + this file). PR #88 open (W-440e3, api pointer, m1.10 run log, runbook clean-up); its run 46170983771 was still running at pause — check it first.
Last item commit: "taxplanning W-440: remove the runbook's W-428c, V16 and V17 steps run on every database with m1.10, and record C18 — the import start stays required; D-1067"
Current position: dev, staging, prod on m1.10 (PR #87 merge 4e6f03c1, Flyway v17; V17 held_trades applied — never edit it). Not released: W-440e3 (PR #88).
Next step       : 1. gh run view 46170983771 → green: owner "merge #88". 2. Release m1.11 from #88 (no migration, no runbook step; same merge+release prompt as m1.10) BEFORE the first broker import — m1.10 lacks W-440e3. 3. First import: aliases (Broker Imports req 1), start per broker/holder (req 3, the day after the last hand-typed trade), import. 4. 2026-11-29: runbook §1.2 count. 5. W-337j4 from 2026-12-05 (Atlas clusters, after a clean week). 6. W-440: Fyers buy sample.
Files touched   : none (all committed).
Flags for owner : V14 reached all three databases before m1.10 from a w-337 build (prod 08:07, staging 12:58, dev 13:36 UTC) — cause not recorded. Delete *-pre-w428c dumps and .env.pre-w428c copies once satisfied (personal data). Branch w-337-runlog-m1.10 is contained in w-337: delete it. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; ask "commit and push" explicitly; OrbStack: `orb start`, DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; SQL via postgres:18 psql. Owner's zsh: no inline # comments.
  Jars: m1.10 ../wealthlens-m1.10-pg/backend/target (all three run it). env files ~/wealthlens-runs/{dev,staging,prod}.env (600). Worktrees: ../wealthlens-m1.10-pg, ../wealthlens-runlog-m1.10.
Updated         : 2026-11-28 (session 128, paused)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must equal "Last item commit"
git status --short                              # must be empty
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
