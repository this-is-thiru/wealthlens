# Batch 23 — hand-off to the builder (W-606; 2026-12-21; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it, and the repository's `CLAUDE.md` engineering standards apply. Build **only** `plans/W-606.md`
(D-1488, C1 – C3 as recommended). Not approved, do not build: W-582, W-599 – W-601.

**Before you start:** branch `m1.38` (PR #135); `git status` clean except `AGENTS.md` and `.DS_Store`. Read `plans/W-606.md` and D-1488.
Run Maven normally (`./mvnw`); if it cannot open `~/.m2`'s lock, add `-Dmaven.repo.local=/private/tmp/m2`. Integration tests need
Docker: `orb start`, then prefix with
`DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`.

**Build**
- **C1:** `shared/util/parser/ExcelColumn`: one new factory beside `money` for an amount that may be unknown — `null` leaves the cell
  empty, any other value is rounded with `TMoney.scale` as `money` does. Name it for the concept (an amount that can be unknown); Javadoc
  says why it differs from `money` (D-1488). First check how `ExcelWorkbooks` writes a `null` value; if it does not leave the cell
  empty, stop (R13). `PortfolioExportColumns.ASSETS`: `price` and `totalValue` use it; every other `money` column is unchanged.
- **C2:** `PortfolioExcelExporter.transactionQuantities` builds its rows from `AssetResponse.getLotEvidence()` (one row per entry);
  `TransactionQuantity` gains cost evidence and acquisition-date bound; `TRANSACTION_QUANTITIES` gains two `text` columns
  (`Enum::name`) with field names `costEvidence` and `acquisitionDateBound` and two new `ExcelHeaders` constants (look for existing
  headers first). Keep the existing four columns and their order; the date keeps the format the sheet writes today.
- **C3:** nothing else changes (JSON routes, the transaction export, the template).

**Tests** — `PortfolioExcelExporterTest` (read its existing helpers first; read cells back as it already does)
1. `assets_whenPriceIsUnknown_leavesPriceAndValueEmpty`: a holding with `price` and `totalValue` `null` → both cells empty (no
   number); a second holding at 100.00 and 1,000.00 → those numbers.
2. `assets_whenTheBreakdownIsIncluded_writesOneRowPerLotEvidence`: `lotEvidence` = (2023-03-31, `UNKNOWN_COST`, `ON_OR_BEFORE`, 10) and
   (2024-01-10, `COMPLETE`, `EXACT`, 10) → two rows on the breakdown sheet with those dates, evidence, bounds and 10.00 each.
- If an existing test of this class expected the breakdown from `transactionQuantities` and now differs, stop and report (R13).

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- **Test-only fixes are yours (D-1454)**, listed in the report; never change an expected value.
- Run, and paste **every** class's "Tests run" line in full, for: `PortfolioExcelExporterTest`, `EntityExportIntegrationTest`,
  `HoldingsCostEvidenceIntegrationTest`, `ArchitectureTest`; and `./mvnw validate`. Name classes; no package globs. **No full tier,
  no `-Pbenchmark`.**
- **Bites:** (a) `price` back on `money` → test 1 sees 0.00; (b) the breakdown back on `transactionQuantities` → test 2 fails. Revert each
  byte for byte and paste each failure.
**R13 answer (2026-12-21, D-1488) — the two existing exporter tests C2 changes**
- agy stopped: `PortfolioExcelExporterTest` checks the four-column breakdown and builds it from `transactionQuantities`. C2 changes
  exactly that; the plan should have named these tests (planning gap). `ExcelSheet.java:45` – `:47` leaves a `null` cell blank (C1 holds).
- `assets_whenBreakdownRequested_headersMatchTheValues`: expected headers become six — the existing four in order, then the two new
  headers. The `asset()` fixture also sets `lotEvidence` to (2025-04-01, `COMPLETE`, `EXACT`, 10), matching its
  `transactionQuantities` entry, so row 1 cell 2 stays `"2025-04-01"`; add that cells 4 and 5 read `COMPLETE` and `EXACT`.
- `assets_whenTransactionQuantitiesAreNull_doesNotFail` becomes `assets_whenLotEvidenceIsNull_doesNotFail`: it sets `lotEvidence` to
  `null`; the exporter skips a holding with no list, as it skips a missing map today.
- No other expected value in the class may change; if a third test moves, stop again (R13).

- Do not commit. Report "W-606 built" with the files changed, every test line, both bites and any test-only fixes.
