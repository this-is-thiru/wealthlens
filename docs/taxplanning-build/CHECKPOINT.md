# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-386c DONE (D-1097), on bonds-charges-privacy-rebuilds → PR #95 (W-437b/c, W-382b, W-388a, W-386b, W-387, W-385c, W-386c).
Stage           : 6 (DONE). Owner: "commit it and push" (W-386c). V1 frozen: owner "we are going to obsolete v1 flow, just focus on v2".
Last item commit: "taxplanning W-386c: refuse a sale or a sideless trade handed to the P&L buy fold — one was skipped without a word, the other only logged; V1's P&L gaps move to W-416; D-1097"
Current position: dev, staging, prod on m1.12 (Flyway v18). W-437b (V19), W-437c (V20), W-385c (V21), W-382b, W-388a await their release; runbook §1.10, §1.11, §1.12. Next D-row: D-1098.
Next step       : PR #95 CI, then the owner merges it. Next by order: owner to rule W-381 / W-385 (6)–(9) / W-386 (5)–(8), W-388 (4)–(9); W-440 Fyers sample; W-337j4 from 2026-12-05.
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
