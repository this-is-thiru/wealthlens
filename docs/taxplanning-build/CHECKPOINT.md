# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-388a — DONE (D-1093), committed on branch w-388a (off w-382b, off w-437c). W-382b DONE (D-1091) on w-382b. W-437b/c DONE on w-437c, PR #94 → master, CI green.
Stage           : 6 (DONE). Owner: "commit it and push" (W-388a).
Last item commit: "taxplanning W-388a: tell the privacy notice true and answer a search filter's mistakes as the caller's — the notice said BCrypt, a filter without isDateField answered 500, and STARTS_WITH ran the caller's wildcards; D-1093"
Current position: dev, staging, prod on m1.12 (Flyway v18). W-437b (V19), W-437c (V20), W-382b, W-388a await their release; runbook §1.10, §1.11. Next D-row: D-1094.
Next step       : owner merges PR #94 (w-437c → master, green); then a PR w-388a → master carries W-382b + W-388a (when asked). Next by order: owner to rule W-381 / W-385 / W-386 remaining parts, W-388 (4)–(9); W-440 Fyers sample; W-337j4 from 2026-12-05.
Verified        : W-437c: BondCapitalGainsTest red (10 refused) then 10/10 by hand; bite probe (unlisted row's listed limit 0→1) → 6 fail, restored; unit 34 classes 769/0; integration BondSaleDraft 2/0 (bill 1,17,000 by hand), InstrumentBondFacts 3/0, FlywaySchemaBaseline 5/0, RouteAccess 8/0, ApiCollectionContract 1/0; Modulith 1/0; validate clean.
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
