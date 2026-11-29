# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-437a (P) — fund sales computed, not refused. a1 DONE 49b2dda8 (D-1076). a2 DONE (D-1077): 3 RS-CG-TERM rows (CG-TERM-UNIT-EQUITY-ORIENTED / -SPECIFIED / -OTHER), DeemedShortTerm, fund limbs on 4 CG-PART rows, relocked (law .130/.133, content .31/.32), HeldAssetsViewService reads fund shares.
Stage           : session 130: W-437a2 committed and pushed on w-337 (C1–C4 accepted). Check its pipeline run, then step 4.
Last item commit: "taxplanning W-437a2: give a mutual-fund unit its term and rate from its fund's registered shares — a fund sale was refused for want of any RS-CG-TERM or RS-CG-PART row; D-1077"
Current position: dev, staging, prod on m1.11 (aa6b9880, Flyway v17). Unreleased on w-337: W-441, W-442, W-385a, W-382a, W-384, W-436, W-437a1 (V18), W-437a2. Next D-row: D-1079 (D-1078 is W-381a's, another session, worktree ../wealthlens-w381, unmerged).
Next step       : 1–2 DONE (C1–C4 accepted; three classes green). 3. DONE: committed and pushed; check the pipeline run for w-337. 4. Release m1.12 (V18: runbook §1.5 precheck first). 5. Runbook §1.4, §1.5 per DB. 6. W-337j4 from 2026-12-05. 7. W-437b, W-437c. 8. W-440 Fyers buy sample.
Files touched   : rule rows + locks + content (acts 1961 s.50AA, claim-catalogue, coverage, explanations), rule-sets.json, DeemedShortTerm, RuleDefinition, DefinitionJson, CapitalGainsTerm, BucketOutcome, TaxCalculator, ReasonCodes, RuleIds, HeldAssetsViewService, CapitalGainsAdapter; tests FundUnitCapitalGainsTest, FundSaleDraftIntegrationTest + pins; DECISIONS, BACKLOG, sources note E13/S6, this file. git status shows them.
Flags for owner : Owner's machine runs hot: run Maven under nice -n 19, single classes only. Two sessions in one folder clash (session 129). V14-before-m1.10 cause unrecorded. Delete *-pre-w428c dumps / .env.pre-w428c. Branch w-337-runlog-m1.10 can go. W-418 needs the broker statement. W-416 waits.
Env notes       : NO Claude attribution; "commit and push" explicitly; every runbook commit → republish WL-A-2 + read back; OrbStack: DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock; full tiers on pipeline only; never cd inside $ (cwd trap hit again). citation-baseline.json may only shrink; content text holds no figures (SC-2).
  Jars: m1.11 ../wealthlens-m1.11-pg/backend/target. env files ~/wealthlens-runs/{dev,staging,prod}.env (600).
Updated         : 2026-11-29 (session 130)
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline --grep='^taxplanning W-' -1   # must equal "Last item commit"
git status --short                              # must be empty
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
