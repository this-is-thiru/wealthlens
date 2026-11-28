# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-440 in progress (P): W-440a (D-1054), W-440b (D-1056), W-440c1 – c4 DONE (D-1058 – D-1061). W-440a gap closed (D-1062, count 0; old-key lookup removed, uncommitted). C16 recorded (D-1063): held-for-confirmation design, build W-440e1 – e3 after C17. W-440 stays P.
Stage           : W-440e1 committed and pushed (D-1064; run: check on resume). D-1062/D-1063 pushed e46d672d (run 46163187098).
Last item commit: "taxplanning W-440e1: hold a broker-import row that resembles a trade entered by hand for the owner's answer — the upload key matches only identical rows, so the same trade typed and imported would record twice; D-1064"
Current position: dev, staging, prod on m1.9. On w-337, not yet released: W-428c, W-430 – W-435, W-436 – W-440a. Before the next release on each database: runbook §1.1.
Next step       : 1. Check the pipeline run of the W-440e1 commit. 2. W-440e2, W-440e3. 3. A Fyers buy sample; api-collection requests (now also held-trades). 4. #87 green → "merge #87" → release → runbook §1.1, §1.5. 5. 2026-11-29: runbook §1.2 count. 6. W-337j4 due 2026-12-05.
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
