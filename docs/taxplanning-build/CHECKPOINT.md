# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-440 in progress (P): W-440a (D-1054), W-440b (D-1056), W-440c1 – c4 DONE (D-1058 – D-1061). W-440 stays P: the W-440a gap (backfill or C8b, owner to rule); api-collection requests.
Stage           : W-440c4 committed and pushed (its run to check). W-440c3 pushed d4c6395d, run 46156028807 green. W-440c2 pushed 6b42e740, run 46153306021 green. W-440c1 pushed dceef98c, run 46151814320 green. 46147876089 (W-440a) and 46149271500 (W-440b) green.
Last item commit: "taxplanning W-440c4: import Fyers tradebook CSVs through V2, the exchange named for the file — Fyers writes no exchange and no ISIN, so the owner names one and the symbol is registered; D-1061"
Current position: dev, staging, prod on m1.9. On w-337, not yet released: W-428c, W-430 – W-435, W-436 – W-440a. Before the next release on each database: runbook §1.1.
Next step       : 1. Check the W-440c4 run. 2. Owner to rule the W-440a gap (backfill or C8b). 3. A Fyers sample with a buy. 4. api-collection requests. 3. #87 green → "merge #87" → release → runbook §1.1. 4. 2026-11-29: runbook §1.2 count. 5. W-337j4 due 2026-12-05.
Files touched   : (none). Broker samples only in the session scratchpad (personal data) — never in the repo.
Flags for owner : W-440 open gap: rows uploaded before W-440a + a later overlapping file still double (backfill or C8b). W-337j4 due 2026-12-05. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; ask "commit and push" explicitly; OrbStack: `orb start`, DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; SQL via postgres:18 psql. Owner's zsh: no inline # comments.
  Jars: m1.9 ../wealthlens-m1.9-pg/backend/target (all three run it). env files ~/wealthlens-runs/{dev,staging,prod}.env (600). No app running.
Updated         : 2026-11-28 (session 128)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must equal "Last item commit"
git status --short                              # must list exactly "Files touched" (plus this file)
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
