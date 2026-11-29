# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-437a (P) — fund sales computed, not refused. a1 DONE 49b2dda8 (D-1076). a2 DONE (D-1077): 3 RS-CG-TERM rows (CG-TERM-UNIT-EQUITY-ORIENTED / -SPECIFIED / -OTHER), DeemedShortTerm, fund limbs on 4 CG-PART rows, relocked (law .130/.133, content .31/.32), HeldAssetsViewService reads fund shares.
Stage           : session 130: W-437a2 pushed, PR #89 (w-337 → master, m1.12) run 46264947259 green on 254c5975. PR #90 (W-381a, W-386a, W-381b from the worktree session) merged into w-337 — #89's new run checks them (W-381b never run anywhere before).
Last item commit: "taxplanning W-437a2: update the three pins the release PR's run found — V18's migration, the 2026-27 law version and the pack review moved with W-437a1 and W-437a2; D-1077"
Current position: dev, staging, prod on m1.11 (aa6b9880, Flyway v17). Unreleased on w-337: W-441, W-442, W-385a, W-382a, W-384, W-436, W-437a1 (V18), W-437a2, W-381a, W-386a, W-381b. Next D-row: D-1081../wealthlens-w381, unmerged).
Next step       : 1–2 DONE (C1–C4 accepted; three classes green). 3. DONE. 4. Check PR #89's latest run (CI runs only on a PR to master); then the owner merges #89 and runs §1.5's precheck (three blocks given in session 130); then tag m1.12, build the jar in ../wealthlens-m1.12-pg, start per DB. 4a. After the release: runbook §1.4 – §1.8 per DB. 6. W-337j4 from 2026-12-05. 7. W-437b, W-437c. 8. W-440 Fyers buy sample.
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
