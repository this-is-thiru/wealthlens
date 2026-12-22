# Batch 28 — hand-off to the builder (W-590; 2026-12-21; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it; the repository's `CLAUDE.md` engineering standards apply. Build **only** `plans/W-590.md` (D-1513,
C1 – C4). Not approved: W-608, W-599b, W-600b, W-600c, W-601b.

**Before you start:** branch `m1.41`, `git status` clean except `AGENTS.md` and `.DS_Store`. Read `plans/W-590.md`, `plans/W-586d.md`,
D-1513. Docker for the integration classes (`DOCKER_HOST` to OrbStack's socket).

**Build**
1. **Sources.** In a scratch directory outside the repo, download every January 2018 weekday file:
   NSE `https://archives.nseindia.com/content/historical/EQUITIES/2018/JAN/cmDDJAN2018bhav.csv.zip`, BSE
   `https://www.bseindia.com/download/BhavCopy/Equity/EQ_ISINCODE_DDMM18.zip` (a browser User-Agent; BSE also a Referer
   `https://www.bseindia.com/`). A 404 is a holiday: list it. 31-1-2018's sha256 must start `0a1f4347` (NSE) and `f1102610` (BSE).
2. **C2, generator** `docs/taxplanning-build/tools/w590_valuations_2018.py <repo> <dir>` (`python3 -I`, standard library only): NSE series
   EQ, BE, BZ, SM, ST, MF, IV, IT; BSE `SC_TYPE` Q. Per (ISIN, exchange): HIGH on 31-1-2018, else the latest earlier January day's HIGH with
   that `quotedOn`. Writes `backend/src/main/resources/data/portfolio/valuations-2018-01-31.json`: `valuedOn`, `sources` (each file used: URL,
   sha256), `quotes` sorted by ISIN then exchange (`isin`, `exchange` NSE|BSE, `symbol` or scrip code, `high` as in the file, `quotedOn`).
   Docstring: how to run, and that the output is committed. Paste the counts per exchange and the number of walked-back quotes.
3. **C1, migration** `V73__instrument_valuation_exchanges.sql` (module `portfolio`, `portfolio.` prefix): add `exchange TEXT`, `quoted_on DATE`;
   replace the V70 unique with `UNIQUE NULLS NOT DISTINCT (stock_code, valued_on, exchange)`; check `quoted_on IS NULL OR quoted_on <= valued_on`.
   Entity, `InstrumentValuation` (`Optional<String> exchange`, `Optional<LocalDate> quotedOn`; an exchange must be one
   `TradeExchangeProperties` accepts for EQUITY), the repository key, `InstrumentValuationService.register` keyed by (code, date, exchange).
4. **C3, seed** `POST /api/v1/admin/portfolio/instrument-valuations/seed` (SUPER_USER) on the existing controller, a service that reads the file,
   maps each ISIN through `InstrumentAliasService` (the ISIN alias whose days cover `valuedOn`), and calls `register` once. Answers created,
   skipped, `handEntered` (codes left), `unregistered` (ISIN count). An api-collection request for it (submodule pushed first).
5. **C4, engine.** `SaleValuationBasis`/`SaleValuations` publish per (valuedOn, exchange, quotedOn), a hand row alone when one exists that day;
   `CapitalGainsInput.Valuation` gains `Optional<String> exchange`, `Optional<LocalDate> quotedOn` (`NON_EMPTY`; land unchanged);
   `CapitalGainsAdapter` carries them. `GrandfatheredCost` gains `acrossExchanges` (enum, `HIGHEST`) and `lastTradedBefore` (boolean);
   `CapitalGainsGrandfathering.valueOn`: a value with no exchange stands; else the exchange values for the date, each refused when
   `quotedOn < valuedOn` and `lastTradedBefore` is false, then the choice. Both versions of `CG-COST-GRANDFATHER`: `HIGHEST`, `true`, the
   clause and FAQ citation in `_note`. Relock both packs (`run_relock.sh`); synthetic pack: generator, then spike, then delete it (W-607).
6. **Runbook §1.68** in `post-deployment-runbook.md`: when, who, the seed curl per environment, a read-only count by exchange before and after,
   "a second run is safe", way back (backup, then delete rows with an exchange). Same commit.

**Tests** (methods `method_whenCondition_expectedResult`, `// Given // When // Then`, money by `MoneyAssert`): figures 1 – 5 of the plan in
`GrandfatheredCapitalGainsTest`; register and seed cases (identical skipped, hand row left, unregistered counted, a second run 0 created, an
ISIN mapped by its days) in a new `InstrumentValuationSeedIntegrationTest` and `InstrumentValuationIntegrationTest`; the generator's INFY
lines: NSE 1166.6, BSE 1166.00.

**Rules**
- Build only what the plan says; a wrong plan → stop and report (R13). Test-only fixes are yours (D-1454), listed.
- Run and paste every "Tests run" line: `GrandfatheredCapitalGainsTest`, `CapitalGainsAdapterTest`, `CapitalGainsSummaryServiceTest`,
  `CapitalGainsInputTest`, `InputsFingerprintTest`, `ComputedTaxJsonTest`, `PackReviewTest`, `TaxYear2025RulePackTest`, `RulePackLoadTest`,
  `SyntheticPackGeneratorTest`, `SyntheticPackTest`, `InstrumentValuationIntegrationTest`, `InstrumentValuationSeedIntegrationTest`,
  `FlywaySchemaBaselineIntegrationTest` (append V73), `SchemaPerModuleIntegrationTest`, `RunbookStatementsIntegrationTest`,
  `ApiCollectionContractIntegrationTest`, `RouteAccessIntegrationTest`, `WealthLensModulithTest`, `ArchitectureTest`, `./mvnw validate`.
  No full tier, no `-Pbenchmark`.
- **Bites:** HIGHEST → lowest fails figure 1; the ISIN-day filter dropped fails the mapping case. Paste each failure, revert byte for byte.
- Do not commit. Report "W-590 built" with files, every test line, the generator's counts, the bites and any test-only fixes.
