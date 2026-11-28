# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-440 in progress (P): W-440a (D-1054), W-440b (D-1056), W-440c1 – c4 DONE (D-1058 – D-1061). W-440a gap closed (D-1062, count 0; old-key lookup removed, uncommitted). C16 recorded (D-1063): held-for-confirmation design, build W-440e1 – e3 after C17. W-440 stays P.
Stage           : D-1062 + D-1063 committed and pushed (run: check on resume). W-440c4 pushed c41d79cf, run 46157502065 green. W-440c3 pushed d4c6395d, run 46156028807 green. W-440c2 pushed 6b42e740, run 46153306021 green. W-440c1 pushed dceef98c, run 46151814320 green. 46147876089 (W-440a) and 46149271500 (W-440b) green.
Last item commit: "taxplanning W-440: remove the old upload-key lookup, and record C16 — no database holds an old key (owner's count 0), and a trade entered by hand and imported is to be held for the owner's answer; D-1062, D-1063"
Current position: dev, staging, prod on m1.9. On w-337, not yet released: W-428c, W-430 – W-435, W-436 – W-440a. Before the next release on each database: runbook §1.1.
Next step       : 1. Check the pipeline run of the D-1062 commit. 2. C17: the match's price margin (owner's value), then plan/build W-440e1. 3. A Fyers buy sample. 3. api-collection requests. 3. #87 green → "merge #87" → release → runbook §1.1. 4. 2026-11-29: runbook §1.2 count. 5. W-337j4 due 2026-12-05.
Files touched   : none (all committed).
Flags for owner : W-337j4 due 2026-12-05. W-418 needs the broker statement. W-416 waits.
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
