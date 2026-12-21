# Batch 17 — hand-off to the builder (W-586g g3; 2026-12-21; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it, and the repository's `CLAUDE.md` engineering standards apply. Build **only**
`plans/W-586g.md` § Part g3 (D-1473, C1 – C7 as recommended; C5 as changed by D-1474). Not approved, do not build: W-582, W-598 – W-601, W-604.

**Before you start:** branch `m1.38` (PR #135); `git status` clean except `AGENTS.md` and `.DS_Store`. Read `plans/W-586g.md` § Part g3
and D-1473. Run Maven normally (`./mvnw`); if it cannot open `~/.m2`'s lock, add `-Dmaven.repo.local=/private/tmp/m2`. Integration
tests need Docker: run `orb start` first, then prefix with
`DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`.

**Points to hold to**
- C2: take the table list from `UserRecordsErasureService.erase`; each delete is a scoped derived query (`deleteByEmailAndAccountHolderIdAndBrokerName`
  or the entity's own field names; check each entity before naming). Do not change account erasure.
- C3 runs before any delete; the 400's message names the transfer id and date.
- C4: `recomputeCharges` lives beside `recomputeGains` in `ProfitAndLossService` and rebuilds only the charge side from `UserChargeEntity`
  rows (`transactionDate`, `amountByCode`); it must give the same summary `mergeChargeSummary` builds for the same rows. Read sale rows and
  charges for the year **after** the deletes flush, in the same transaction (D-1448).
- C5 (changed by D-1474, after your R13 stop): publish a new `HoldingsReset` event, not `HoldingCorrected`; add a second handler to
  `DraftHoldingsChangedListener` and a `resets` list (`{brokerName, at}`) to `DraftHoldingsChanged`, leaving `correctionIds` and
  `recordHoldingsChange` as they are. A stored value without `resets` must read back as an empty list (plan test 6).
- C1: a request and a response type that name their fields (`RequestContractTest`, `ResponseContractTest`), `@Valid` body, a `/me` route
  (`RouteAccessIntegrationTest`). The name check compares exactly (no trimming or case folding) and a mismatch is a 400.
- A new field on an existing service: grep its `@InjectMocks` tests, which compile with it null.
- `api-collection`: add a request for the new route in the submodule; do not commit it.
- No migration; do not edit the runbook.

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- **Test-only fixes are yours (D-1454):** a correction that only makes a planned test able to fail, keeping its intent, you make and
  list in the report. A change to design, a step or an expected figure still stops.
- Run, and paste each class's "Tests run" line for: the classes you add or change; `ProfitAndLossServiceTest`,
  `ProfitAndLossIntegrationTest`, `HoldingRebuildTest`, `UserRecordsErasureServiceTest`, `HoldingCorrectionServiceTest`;
  `ApiCollectionContractIntegrationTest`; `RequestContractTest`; `ResponseContractTest`; `RouteAccessIntegrationTest`;
  `WealthLensModulithTest`; `HoldingCorrectedIntegrationTest`; and `./mvnw validate`.
  Claude does not re-run what you report, so a missing line is a missing check. No full tier, no `-Pbenchmark`.
- Run the plan's two bites, revert each byte for byte, and report the failing test names.
- Do not commit. Report "W-586g g3 built" with the files changed, the test lines, the bite results and any test-only fixes.

## Review fix 1 (owner approved 2026-12-21) — held trades go too; the charge refold reads trade charges only

Found at review of the first build:
- **Held trades are not deleted.** C2 says held and pending trades; account erasure clears both (`UserRecordsErasureService.java:73`,
  `heldTradeService.deleteByEmail`). `HeldTradeEntity` carries `brokerName` and `accountHolderId` (`HeldTradeEntity.java:89`, `:93`), but
  `BrokerHolderResetService.reset` deletes only pending trades.
- **The charge refold folds AMC.** `recomputeProfitAndLoss` reads `findByEmailAndAccountHolderIdAndTransactionDateBetween`, every event.
  Only BUY and SELL charges ever reach the P&L charge summary (`PortfolioService.java:532`, `:538`); `AMC_CYCLE` rows
  (`AmcChargeService.java:140`) never do, so a reset would add the holder's AMC at other brokers to that year's P&L.

Build:
- Add a scoped `HeldTradeRepository` delete for email, holder and broker (check the entity's field names first) and call it in `reset`
  beside the pending delete; add `deletedHeldTrades` to `BrokerHolderResetResponse`.
- Replace the remaining-charges read with one limited to `TRADE_CHARGE_EVENTS` (`…AndEventInAndTransactionDateBetween`); drop the
  unlimited finder if nothing else calls it (grep `src/main` and `src/test`).
- `BrokerHolderResetServiceTest`:
  - `reset_whenHeldTradesExistAtTwoBrokers_deletesOnlyTheResetBrokersHeldTrades`: the held-trade delete is called with ZERODHA and
    H, and its count (1) is in the response's `deletedHeldTrades`.
  - `reset_whenTheHolderHasAmcCharges_refoldsChargesFromTradeChargesOnly`: stub the remaining-charges read with
    `eq(BrokerHolderResetService.TRADE_CHARGE_EVENTS)`, returning one BUY row; verify `recomputeCharges` receives exactly that row.
- **Bites:** drop the held-trade delete call (the first test fails); restore the unlimited charges read (the second fails). Revert each
  byte for byte and report the failing test names.

Report "W-586g g3 fix 1 built" with the "Tests run" line of **every** class this hand-off's Rules list names, the two new tests'
class, `./mvnw validate`, both bites, and any test-only fixes. The first report reached review without its test lines.
