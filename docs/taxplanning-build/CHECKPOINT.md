# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-440 (P): a–c4, e1–e3 DONE (D-1053 – D-1067); api-collection "Broker Imports" e8a0a88. Only open: a Fyers sample with a buy.
Stage           : session 129: W-437a1 (D-1076) committed and pushed; other session's W-384 (D-1074), W-436 (D-1075) pushed with it. Next W-437a2 (rows + DeemedShortTerm + relock). Not released: W-441, W-442, W-385a, W-382a, W-436, W-437a1; runbook §1.4, §1.5 wait for the release.
Last item commit: "taxplanning W-437a1: record each fund's holdings shares per tax year and carry them to the tax engine — a fund sale's term and rate turn on them, and the registry held no fund class; D-1076"
Current position: dev, staging, prod on m1.11 (PR #88 merge aa6b9880, tag pushed; started 2026-11-29 01:59 / 02:00 / 02:01 UTC, Flyway v17, nothing applied; run log written). V17 held_trades — never edit it.
Next step       : 1–2 DONE (session 129): #88 merged aa6b9880; m1.11 tagged, pushed, running on dev, staging, prod (run log written). 3. First import: aliases (Broker Imports req 1), start per broker/holder (req 3, the day after the last hand-typed trade), import. 4. DONE: §1.2 count read on all three (1/1, 14/1, 12/1), logged, §1.2 removed. 5. W-337j4 from 2026-12-05 (Atlas clusters, after a clean week). 6. W-440: Fyers buy sample.
Files touched   : none (all committed).
Flags for owner : V14 reached all three databases before m1.10 from a w-337 build (prod 08:07, staging 12:58, dev 13:36 UTC) — cause not recorded. Delete *-pre-w428c dumps and .env.pre-w428c copies once satisfied (personal data). Branch w-337-runlog-m1.10 is contained in w-337: delete it. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; ask "commit and push" explicitly; OrbStack: `orb start`, DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; SQL via postgres:18 psql. Owner's zsh: no inline # comments.
  Jars: m1.11 ../wealthlens-m1.11-pg/backend/target (all three run it). env files ~/wealthlens-runs/{dev,staging,prod}.env (600). Worktrees: ../wealthlens-m1.11-pg, ../wealthlens-m1.10-pg, ../wealthlens-runlog-m1.10.
Updated         : 2026-11-29 (session 129)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must equal "Last item commit"
git status --short                              # must be empty
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
