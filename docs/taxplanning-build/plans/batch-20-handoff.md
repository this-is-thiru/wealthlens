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
**R13 answer (2026-12-21, D-1480) — the per-file family read**
- agy stopped: `groupRows` calls `importFamilies` (whole-user, kept so by C1) in the request's context before the group loop, so
  group 1's flushes saw its rows (test 1: 8, test 2: 3). Planning gap, not a build fault.
- Add one more `entityManager.clear()` in `BrokerTradebookImport.record`, right after `groupRows(...)` and before the group loop,
  with a one-line comment: the per-file family read loads the whole user (D-1480). Nothing else changes; `importFamilies` stays
  whole-user (it runs once per file).
- Then finish: every class's "Tests run" line on the list above, bites (a) and (b), the EXPLAIN output, and **bite (c)**: remove the
  new clear → test 1 fails with 8. Revert byte for byte.

**Review fix 1 (2026-12-21) — prove the year-row query against the database**
- Why: `ProfitAndLossServiceTest` used to prove that the year leaves out another holder and the day before it starts; that filter
  is now in SQL (`TradeOutcomeRepository.findHolderYearRows`), and the unit test only stubs it. Nothing runs the query itself.
- Add one test to `ProfitAndLossExactSumIntegrationTest` (same trade route and P&L route; widen its `trade` helper to take a holder,
  and make the second holder as `BrokerHolderResetIntegrationTest:153` does):
  `recordSale_whenOtherHoldersAndYearEdgesHaveSales_sumsOnlyTheHoldersYear`. Trades, in this order:
  holder 1 buys 40 INFY at 100 on 2023-03-01; holder 2 buys 10 at 100 on 2023-03-01 and sells 10 at 150 on 2023-06-01;
  holder 1 sells 10 at 110 on 2023-03-31, 10 at 120 on 2023-04-01, 10 at 130 on 2024-03-31, 10 at 140 on 2024-04-01.
  Expected, holder 1, `financialYear=2023-2024`, EQUITY / DELIVERY `sellAmount`: 10 × 120 + 10 × 130 = **2,500.00** (the
  2023-03-31 and 2024-04-01 sales are other years; holder 2's 1,500 is another holder's). Assert with the class's `assertCanonical`.
- Property exclusion is not asserted here: a property row folds into its own asset type, not EQUITY, so this figure cannot see it.
- **Bite (d):** remove `t.accountHolderId = :accountHolderId` from the query → 4,000.00 (2,500 + 1,500). Revert byte for byte.
- Run `ProfitAndLossExactSumIntegrationTest` and `ProfitAndLossServiceTest` and paste both "Tests run" lines, the bite's failure, and
  `./mvnw validate`. Report "W-604 p3 fix 1 built".

- Do not commit. Report "W-604 p3 built" with the files changed, every test line, both bites, the EXPLAIN output and any test-only fixes.
