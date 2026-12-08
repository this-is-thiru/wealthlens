# CHECKPOINT — where to pick up

**Overwrite this file, never append.** Keep it under ~25 lines. Update it **before** telling the
owner anything, so a session cut off mid-message loses nothing. Rules: `00-START-HERE.md` §5b.

```
Item            : W-531 done (D-1306); W-532 built, committing next. m1.27 held until W-531 – W-534 are done.
Stage           : session 155 (2026-12-08): W-531 committed.
Last item commit: "runbook W-531: ask before the release for rows whose code has no ISIN at all — the precheck named valid_from and valid_to, which V44 adds in the same release, so it failed on every database; D-1306"
Branch / PR     : m1.26-runlog (from master 66669eaa; run log a7efd33b), up to date with origin, no PR yet. Worktree ../wealthlens-m1.26 at tag m1.26.
Current position: m1.26 on dev, staging, prod (v43). Next D-row: D-1308. Next W-id: W-536. Runbook §1: only §1.3, §1.5, §1.11 (the owner's registers); next number §1.41; §1.40 is W-532's (removal W-535); §1.38 is W-521's (removal W-528), §1.39 W-522's (removal W-529). Next Flyway: V47.
Next step       : release m1.27 held: prechecks (pre-V44 form, valid_from/valid_to not yet present) run on prod (§1.38 0 rows; §1.39 264 rows, >= 88 codes) and staging (0; 231 rows, plus test codes A, DFFGGGGG, INVESTMENT TRACKER, STOCK_CODE, ASHOKLEYDUMMY); dev (0; 10 rows, 5 codes: ARE&M, HDFCBANK, IDFCFIRSTB, SUZLON, TCS; no duplicates). Needs: ISINs from the owner's broker/CAS files -> aliases.json; owner to confirm duplicate codes (SUZLON/SUZLONENERGY, CUB/CITY UNION B, AMARAJABAT/ARE&M, fund name variants) and place a code-merge item (proposed W-531) and the AIS short row (proposed W-530); runbook §1.39 precheck needs its pre-V44 form.
Rules learned   : one PR only; no @JsonFormat on response dates (W-403); hosting rows never offered; a new EnteredFacts field needs DraftInputsMapper's stored-draft default (W-089a) and the synthetic pack regenerated. DraftComputationIntegrationTest sits at Checkstyle's 1,500-line FileLength (1,500 now); CorporateActionIntegrationTest at 1,493. Integration fixtures name holders via AbstractIntegrationTest.ownHolderId/holderId. OrbStack may be stopped: `orb start` before integration runs (DOCKER_HOST=unix:///Users/pthirumalayadav/.orbstack/run/docker.sock). Relock bumps also move computed-tax-t8-1.json. New Flyway V<n> scripts also move FlywaySchemaBaselineIntegrationTest.
Flags for owner : AIS: a digit-led row printed right after a table is read as its next row, other columns empty, still SUCCESS (D-1304) — unplaced, owner to place. Machine runs hot: Maven under nice -n 19, single classes only (<= 6 per -Dtest). Dumps *-pre-m1.22, *-pre-m1.19 and *-pre-w399 remain in ~/wealthlens-runs (personal data). W-418 needs the broker statement. S2 – S3 (D-1298) need sources before W-525.
```

## Resume check (run these, compare, then act on "Next step")

```
git log --oneline -E --grep='^[a-z]+ W-[0-9]' -1   # must name "Last item commit"
git status --short                              # clean (or only untracked .DS_Store)
git branch --show-current                       # m1.26-runlog
```

Mismatch -> stop and report both outputs. Match -> do **Next step** and nothing else.
