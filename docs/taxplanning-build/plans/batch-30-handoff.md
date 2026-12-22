# Batch 30 — hand-off to the builder (W-608; 2026-12-21; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it; the repository's `CLAUDE.md` engineering standards apply. Build **only** `plans/W-608.md` (D-1518, C1 – C3).
Start only once W-581 (batch 29) is committed. Not approved: W-609, W-599b, W-600b, W-600c, W-601b.

**Before you start:** branch `m1.41`, `git status` clean except `AGENTS.md` and `.DS_Store`. Read `plans/W-608.md`, `plans/W-590.md`, D-1513, D-1514.

**Build**
1. **Source.** Outside the repo, download `https://portal.amfiindia.com/DownloadNAVHistoryReport_Po.aspx?frmdt=31-Jan-2018` (a browser
   User-Agent). Its sha256 must start `bb4256e716793851`; otherwise stop (R13).
2. **C1 + C2, generator** `docs/taxplanning-build/tools/w608_nav_2018.py <repo> <file>` (`python3 -I`, standard library): rows with 8
   `;`-fields dated `31-Jan-2018` and a positive NAV; each non-empty ISIN of the two ISIN columns gets the row's NAV (as written), scheme code
   and name. Leave out every ISIN that has a quote in `backend/src/main/resources/data/portfolio/valuations-2018-01-31.json`, and print them.
   Writes `backend/src/main/resources/data/portfolio/nav-2018-01-31.json` (`valuedOn`, `source` {url, sha256}, `navs` sorted by ISIN:
   `isin`, `schemeCode`, `nav`). An ISIN given two different NAVs: stop and report. Paste the counts (rows, ISINs, left out).
3. **C3, seed.** `InstrumentValuationSeedService.seed` also reads the NAV file: each ISIN through `stockCodeOfIsinOn`, then
   `InstrumentValuation(code, 2018-01-31, nav, Basis.NAV, Optional.empty(), Optional.of(2018-01-31))`, all in the same one `register` call. An
   existing identical NAV row is `skipped`; a code whose existing no-exchange row differs is reported under `handEntered` and left (not a 400).
   The report adds nothing new beyond the counts it has.
4. **Runbook §1.69** (when, who, the seed curl, read-only count by `basis` before and after, "a second run is safe", way back: backup, then delete
   `basis = 'NAV' AND valued_on = DATE '2018-01-31' AND exchange IS NULL AND created_by = <the seeding user>`). Next number becomes §1.70.

**Tests** (`method_whenCondition_expectedResult`, `// Given // When // Then`, `MoneyAssert`): plan figures 1, 2 in
`GrandfatheredCapitalGainsTest` (a NAV valuation on an equity-oriented fund bucket); figures 3, 4 and a differing hand row in
`InstrumentValuationSeedIntegrationTest`.
**Bite:** drop C2's exclusion in the generator (test fixture: an ISIN in both files) → figure 3 fails; paste it, revert byte for byte.

**Rules**
- Build only what the plan says; a wrong plan → stop and report (R13). Test-only fixes are yours (D-1454), listed.
- Run and paste every "Tests run" line: `GrandfatheredCapitalGainsTest`, `CapitalGainsSummaryServiceTest`, `InstrumentValuationIntegrationTest`,
  `InstrumentValuationSeedIntegrationTest`, `RunbookStatementsIntegrationTest`, `ApiCollectionContractIntegrationTest`, `WealthLensModulithTest`,
  `ArchitectureTest`, `./mvnw validate`. No full tier, no `-Pbenchmark`.
- Do not commit. Report "W-608 built" with files, every test line, the generator's counts, the bite and any test-only fixes.
