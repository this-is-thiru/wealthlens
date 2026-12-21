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
