# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-437c (P) — DONE (D-1089), committed on branch w-437c (off w-437b). W-437b DONE (D-1087). One PR w-437c → w-337 carries both.
Stage           : 6 (DONE). Owner: "raise single PR" (W-437b + W-437c). WL-A-2 republished (runbook §1.11).
Last item commit: "taxplanning W-437c: compute a bond or debenture's sale or redemption from its registered facts instead of refusing it — no RS-CG-TERM row matched BOND, so a draft holding one was refused; D-1089"
Current position: dev, staging, prod on m1.12 (Flyway v18). W-437b (V19) and W-437c (V20) await their release; runbook §1.10, §1.11. Next D-row: D-1090.
Next step       : check the PR's pipeline run (do not wait on it); owner merges into w-337. Then owner rules the order of W-381 / W-382 / W-385 / W-386 / W-388 (recommended W-382, W-385 first); W-440 Fyers sample; W-337j4 from 2026-12-05. Stale BACKLOG row W-437a (shipped in m1.12) to remove with the owner's word.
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
