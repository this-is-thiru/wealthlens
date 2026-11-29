# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-440 (P): a–c4, e1–e3 DONE (D-1053 – D-1067); api-collection "Broker Imports" e8a0a88. Only open: a Fyers sample with a buy.
Stage           : session 129: PR #88 merged (run 46171238766 green), m1.11 released and started on all three. Runbook run log + this file uncommitted on w-337.
Last item commit: "taxplanning W-440: remove the runbook's W-428c, V16 and V17 steps run on every database with m1.10, and record C18 — the import start stays required; D-1067"
Current position: dev, staging, prod on m1.11 (PR #88 merge aa6b9880, tag pushed; started 2026-11-29 01:59 / 02:00 / 02:01 UTC, Flyway v17, nothing applied; run log written). V17 held_trades — never edit it.
Next step       : 1–2 DONE (session 129): #88 merged aa6b9880; m1.11 tagged, pushed, running on dev, staging, prod (run log written). Commit the runbook + this file on "commit and push". 3. First import: aliases (Broker Imports req 1), start per broker/holder (req 3, the day after the last hand-typed trade), import. 4. 2026-11-29: runbook §1.2 count. 5. W-337j4 from 2026-12-05 (Atlas clusters, after a clean week). 6. W-440: Fyers buy sample.
Files touched   : this file, post-deployment-runbook.md (line 25 + three m1.11 run-log rows) — uncommitted.
Flags for owner : V14 reached all three databases before m1.10 from a w-337 build (prod 08:07, staging 12:58, dev 13:36 UTC) — cause not recorded. Delete *-pre-w428c dumps and .env.pre-w428c copies once satisfied (personal data). Branch w-337-runlog-m1.10 is contained in w-337: delete it. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; ask "commit and push" explicitly; OrbStack: `orb start`, DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; SQL via postgres:18 psql. Owner's zsh: no inline # comments.
  Jars: m1.11 ../wealthlens-m1.11-pg/backend/target (all three run it). env files ~/wealthlens-runs/{dev,staging,prod}.env (600). Worktrees: ../wealthlens-m1.11-pg, ../wealthlens-m1.10-pg, ../wealthlens-runlog-m1.10.
Updated         : 2026-11-29 (session 129, m1.11 on all three; runbook + this file uncommitted)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must equal "Last item commit"
git status --short                              # must be empty
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
