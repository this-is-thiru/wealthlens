# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-440 in progress (P): W-440a (D-1054), W-440b (D-1056), W-440c1 – c4 DONE (D-1058 – D-1061). W-440a gap closed (D-1062, count 0; old-key lookup removed, uncommitted). C16 recorded (D-1063): held-for-confirmation design, build W-440e1 – e3 after C17. W-440 stays P.
Stage           : m1.10 on dev, staging, prod (v17), logged 5200abaf; runbook clean-up + D-1067 committed and pushed. W-440e3 + api-collection on PR #88.
Last item commit: "taxplanning W-440: remove the runbook's W-428c, V16 and V17 steps run on every database with m1.10, and record C18 — the import start stays required; D-1067"
Current position: dev, staging, prod on m1.10 (Flyway v17: V17 held_trades is applied — never edit it again). On w-337, not yet released: W-440e3, the api-collection pointer.
Next step       : 1. PR #88's latest run green → "merge #88". 3. 2026-11-29: runbook §1.2 count. 4. Before first import: §1.3 aliases + import start per broker/holder. 5. W-337j4 due 2026-12-05. 6. W-440: a Fyers buy sample. Owner: delete the *-pre-w428c dumps and .env.pre-w428c copies once satisfied (personal data).
Files touched   : none (all committed).
Flags for owner : W-337j4 due 2026-12-05. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; ask "commit and push" explicitly; OrbStack: `orb start`, DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; SQL via postgres:18 psql. Owner's zsh: no inline # comments.
  Jars: m1.10 ../wealthlens-m1.10-pg/backend/target (all three run it). env files ~/wealthlens-runs/{dev,staging,prod}.env (600).
Updated         : 2026-11-28 (session 128)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must equal "Last item commit"
git status --short                              # must list exactly "Files touched" (plus this file)
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
