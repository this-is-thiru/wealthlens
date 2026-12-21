# Batch 22 — hand-off to the builder (W-598; 2026-12-21; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it, and the repository's `CLAUDE.md` engineering standards apply. Build **only** `plans/W-598.md`
(D-1486, C1 – C3 as recommended). Not approved, do not build: W-582, W-599 – W-601.

**Before you start:** branch `m1.38` (PR #135); `git status` clean except `AGENTS.md` and `.DS_Store`. Read `plans/W-598.md` and D-1486.
Run Maven normally (`./mvnw`); if it cannot open `~/.m2`'s lock, add `-Dmaven.repo.local=/private/tmp/m2`. Integration tests need
Docker: `orb start`, then prefix with
`DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`.

**Build**
- **C1:** a record for one entry (buy date, `CostEvidence`, `AcquisitionDateBound`, quantity) in `portfolio/dto`, named for the
  concept (search for an existing word first; no `Info`/`Data` suffix). `AssetResponse` gains `lotEvidence` (a list of it,
  ordered by date, then evidence, then bound); `combineAllDetailsOfEntities` builds it from the held lots, merging lots with the same
  three keys and summing their quantity. The field name must not match any `AssetEntity` field, because the method starts from
  `TJsonMapper.copy` of the first lot.
- **C2:** in the same method, `totalValue` and `price` sum only lots whose evidence is not `UNKNOWN_COST`; `quantity` and
  `totalQuantity` keep every held lot. `price` = known value ÷ known quantity. No known lot → both `null`: `AssetResponse.price` and
  `totalValue` become `Double`. Fix every caller that reads them (compile errors show where).
- **C3:** do not change the export's columns. If a `null` price or value breaks or changes `EntityExportIntegrationTest`, stop (R13).
- Dates as the response already writes them (no `@JsonFormat` on the new record's date; Jackson writes `yyyy-MM-dd`).

**Tests** — new `HoldingsCostEvidenceIntegrationTest` (extends `AbstractIntegrationTest`), through the routes only; set up the opening
the way `SecurityMovementIntegrationTest` or `OpeningBackfillIntegrationTest` records an unknown-cost opening; no SQL seeding.
1. `getAllStocks_whenABoughtLotAndAnUnknownCostOpeningAreHeld_pricesTheKnownLotOnly`: buy 10 INFY at 100 on 2024-01-10; open 10
   INFY at unknown cost, on or before 2023-03-31. `GET /api/v1/me/portfolio/stocks` → quantity 20, price **100.00**, totalValue
   **1,000.00**, `lotEvidence` = [2023-03-31, `UNKNOWN_COST`, `ON_OR_BEFORE`, 10], [2024-01-10, `COMPLETE`, `EXACT`, 10].
2. `getAllStocks_whenOnlyAnUnknownCostOpeningIsHeld_showsNoPrice`: only the opening → price and totalValue `null`, quantity 10, one entry.
3. `getAllStocks_whenTwoBoughtLotsAreHeld_pricesAsBefore`: buy 10 at 100 on 2024-01-10 and 10 at 120 on 2024-02-12 → price **110.00**,
   totalValue **2,200.00**, two `COMPLETE` / `EXACT` entries.
- Use `MoneyAssert` or the class's existing money comparison; never a bare `assertEquals` on money.
- If the opening's date in the answer is not the bound date (2023-03-31) the plan assumed, stop and report what it is (R13).

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- **Test-only fixes are yours (D-1454)**, listed in the report. Never change an expected value in an existing test; if one moves
  because of C2, stop and report it (R13).
- Run, and paste **every** class's "Tests run" line in full, for: `HoldingsCostEvidenceIntegrationTest`, `PortfolioQueryServiceTest`, `PortfolioIntegrationTest`, `HoldingsLotOrderIntegrationTest`, `EntityExportIntegrationTest`, `ResponseContractTest`, `ArchitectureTest`; and
  `./mvnw validate`. Name classes; no package globs. **Do not run a full tier or `-Pbenchmark`.**
- **Bites:** (a) average over every lot again → test 1 sees 50.00; (b) leave `lotEvidence` empty → test 1 fails. Revert each byte for
  byte and paste each failure.
- Do not commit. Report "W-598 built" with the files changed, every test line, both bites and any test-only fixes.
