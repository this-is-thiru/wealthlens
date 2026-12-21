# Batch 20 — hand-off to the builder (W-604 p3; 2026-12-21; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it, and the repository's `CLAUDE.md` engineering standards apply. Build **only**
`plans/W-604.md` § Part p3 (D-1480, C1 – C3 as recommended). Not approved, do not build: W-605, W-582, W-598 – W-601.

**Before you start:** branch `m1.38` (PR #135); `git status` clean except `AGENTS.md` and `.DS_Store`. Read `plans/W-604.md` § Part p3
and D-1480. Run Maven normally (`./mvnw`); if it cannot open `~/.m2`'s lock, add `-Dmaven.repo.local=/private/tmp/m2`. Integration
tests need Docker: `orb start`, then prefix with
`DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`.

**Build — C1, `HoldingRebuildDryRun`**
- `snapshot(email)` (`:258`) gains the stock codes it reads. Whole-user callers keep today's reads unchanged: `differences`,
  `importFamilies`, `actionFamilyKeys`, both `actionHistories`. Give the two shapes one small type of their own (a scope: the user
  and, for a holding, its codes); no `null` meaning "everything" (CLAUDE.md §2).
- `familyOf`, `familyKeys` and `beforeOpening` read the scope of their key(s): start from the key's stock code and add every code a
  ledger row links to it, both ways, until nothing new is added. A link: an applied row on code X (`appliedCorporateActionRepository
  .findByEmail`, already read today) names an action whose `convertedCodes(action, legs)` (`:455`) include Y — X and Y are linked.
- In scope, trades, lots, sale rows and movements are read by email **and** stock code in the scope, custody transfers likewise: new
  repository methods next to today's (`TransactionRepository.findRecordedInTradeOrder` `:99` with the same order;
  `PortfolioRepository.findByEmail` `:27` with `OLDEST_FIRST`; `TradeOutcomeRepository`; `SecurityMovementRepository`;
  `CustodyTransferRepository` with `voided = false`). Search each repository for an existing method first and reuse it.
- Everything after the reads (`appliedIdsByKey`, `families`, `Stored`) is unchanged.

**Build — C2, `ProfitAndLossService.yearRows`** (`:304`)
- A `TradeOutcomeRepository` method returns a projection (a record of the fields `InternalContext.of(TradeOutcomeEntity)` reads, `:470`:
  adjusted buy price, buy and sell quantity, sell price, net profit, the four charges, sell date, asset type, segment, cost evidence)
  filtered in SQL by email, account holder, the sell-date window and asset type ≠ `LAND_OR_BUILDING`. `sumExactly` and
  `InternalContext` read the projection; the arithmetic stays as it is. Not a read-only hint (D-1480).
- Leave `findByEmailAndSellDateBetween` alone if anything else calls it; remove it only if nothing does.

**Tests** — extend `ImportPersistenceContextIntegrationTest` (its `FlushCounter` may record more; keep the first test's assertion)
1. `importTrades_whenAnotherStockHasHistory_rebuildFlushesNoRowOfIt`: the user holds stock B (4 buys recorded first through the
   same import route); a second file backfills stock A with buys dated before A's stored trades (record A's later trades first), so A
   is rebuilt. Expected: no `TransactionEntity`, `AssetEntity` or `TradeOutcomeEntity` of stock B in any flush during the second
   upload — 0. Without C1: more than 0.
2. `importTrades_whenAnotherHolderSoldThatYear_flushesNoSaleRowOfTheirs`: holder 2 has 3 sale rows in FY 2023-24 (via the import
   route for that holder); holder 1's file buys and sells in that year. Expected: no holder-2 `TradeOutcomeEntity` in any flush during
   holder 1's upload — 0. Without C2: 3.
- If a test cannot be set up through the routes as written, stop and report (R13); do not seed rows by SQL.

**Rules**
- Build only what the plan says. If the plan is wrong (for example, a scoped `familyOf` returns a different family than today for any
  existing test), stop, change nothing further and say what you found (R13).
- **Test-only fixes are yours (D-1454)**, listed in the report — e.g. a unit test stubbing `findByEmail` or
  `findByEmailAndSellDateBetween` that now needs the scoped method. Never change an expected value.
- **Indexes:** for each new read, paste `EXPLAIN` from the test database (a short test-only snippet, not committed). If one does a
  sequential scan where today's whole-user read used an index, stop and report; add no migration.
- Run, and paste **every** class's "Tests run" line in full, for:
  `ImportPersistenceContextIntegrationTest`, `UnknownInstrumentHoldTest`, `BackfillOrderIntegrationTest`, `BackfillRebuildRefusedIntegrationTest`, `BrokerImportIntegrationTest`, `BrokerImportPerKeyEquivalenceIntegrationTest`, `BrokerImportRoundTripIntegrationTest`, `BrokerImportStartIntegrationTest`, `CoveredPeriodsIntegrationTest`, `HeldTradeIntegrationTest`, `OpeningBackfillIntegrationTest`, `OpeningSuggestionsIntegrationTest`, `ResidualOpeningIntegrationTest`, `UnknownInstrumentIntegrationTest`, `HoldingRebuildTest`, `HoldingRebuildDryRunTest`, `HoldingRebuildIntegrationTest`, `HoldingRebuildDryRunIntegrationTest`, `HoldingRebuildLateTradeIntegrationTest`, `HoldingRebuildConcurrencyIntegrationTest`, `HoldingReplayTest`, `HoldingsReconciliationServiceTest`, `LateTradeRebuildTest`, `CorporateActionIntegrationTest`, `CorporateActionEntitlementIntegrationTest`, `CorporateActionFactsAndLegsIntegrationTest`, `CorporateActionGapAuditIntegrationTest`, `CorporateActionIsinIntegrationTest`, `CorporateActionRatioIntegrationTest`, `SecurityMovementIntegrationTest`, `GiftMovementServiceTest`, `StockRenameIntegrationTest`, `TenderEventIntegrationTest`, `TradeIsinIntegrationTest`, `ShadowRecordingIntegrationTest`, `PropertySaleIntegrationTest`, `ProfitAndLossServiceTest`, `ProfitAndLossExactSumIntegrationTest`, `ArchitectureTest`, `WealthLensModulithTest`; and `./mvnw validate`. A report without these lines is not a finished report.
- **Do not run `-Pbenchmark` or a full tier.** Claude runs the benchmark on the pipeline.
- **Bites:** (a) give `familyOf` the whole-user scope again → test 1 fails; (b) restore the entity read in `yearRows` → test 2 fails
  with 3. Revert each byte for byte and paste each failure.
- Do not commit. Report "W-604 p3 built" with the files changed, every test line, both bites, the EXPLAIN output and any test-only fixes.
