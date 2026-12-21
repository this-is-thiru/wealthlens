# Batch 16 — hand-off to the builder (W-586g g2; 2026-12-20; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it, and the repository's `CLAUDE.md` engineering standards apply. Build **only**
`plans/W-586g.md` § Part g2 (D-1471, C1 – C6 as recommended). Not approved, do not build: g3, W-582, W-598 – W-601, W-604.

**Before you start:** branch `m1.38` (PR #135); `git status` clean except `AGENTS.md` and `.DS_Store`. Read `plans/W-586g.md` § Part g2 and D-1471. Run Maven normally (`./mvnw`);
if it cannot open `~/.m2`'s lock, add `-Dmaven.repo.local=/private/tmp/m2`. Integration tests need Docker: prefix with
`DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`.

**Points to hold to**
- C2: D must be a date `SecurityMovementService.earlierEntryConflict` accepts; reuse its notion of "first fact" rather than a
  second list of sources.
- C3: the walk is arithmetic over stored facts, no replay loop. A corporate action of the stock between D and the last held sale
  gives a reason, not a figure.
- C4: reuse `CoveredPeriods` / `CoverageTimeline.blockingGapBefore` to decide "behind a blocking gap"; no second gap rule.
- C1: a response type that names its fields (`ResponseContractTest`); a `/me` route (`RouteAccessIntegrationTest`).
- `api-collection`: add a request for the new route in the submodule; do not commit it.
- No migration; do not edit the runbook.

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- **Test-only fixes are yours (D-1454):** a correction that only makes a planned test able to fail, keeping its intent, you make and
  list in the report. A change to design, a step or an expected figure still stops.
- Run, and paste each class's "Tests run" line for: the classes you add or change; every unit test that names a class you
  changed; `ApiCollectionContractIntegrationTest`; `ResponseContractTest`; `RouteAccessIntegrationTest`; `BrokerImportIntegrationTest` (C5
  changes its answer); and `./mvnw validate`.
  Claude does not re-run what you report, so a missing line is a missing check. No full tier, no `-Pbenchmark`.
- Run the plan's two bites, revert each byte for byte, and report the failing test names.
- Do not commit. Report "W-586g g2 built" with the files changed, the test lines, the bite results and any test-only fixes.

## Review fix 1 (owner approved 2026-12-21) — the corporate-action check reads the shared list

Found at review: `OpeningSuggestions.java:50` keeps its own `QUANTITY_CHANGING_ACTIONS` (STOCK_SPLIT, BONUS, DEMERGER). The
repository already has `CorporateActionType.FILTERABLE_CORPORATE_ACTIONS`, the actions a run applies (it adds MERGER,
CONSOLIDATION_WITH_CASH, SCHEME_MERGER and others), and `HoldingsReconciliationService.java:213` uses it for the same kind of check.
With the short list, a merger between `openOn` and the last held sale gives a wrong `atLeast` instead of the reason.

- Delete `QUANTITY_CHANGING_ACTIONS`; `hasCorporateActionBetween` passes `CorporateActionType.FILTERABLE_CORPORATE_ACTIONS`.
  No other change.
- Add `OpeningSuggestionsTest.suggest_whenAMergerFallsBetweenOpenOnAndLastHeldSale_returnsReasonWithoutQuantity`: held INFY sales
  of 50 on 2023-05-02 and 100 on 2023-06-01, nothing recorded, a MERGER of INFY with ex-date 2023-05-15. Expected:
  one suggestion, `openOn` 2023-05-01, `atLeast` empty, `reason` = `OpeningSuggestions.CORPORATE_ACTION_REASON`, both ids.
- The repository stubs must match the list: stub `findByStockCodeAndTypeIn(eq("INFY"), eq(CorporateActionType.FILTERABLE_CORPORATE_ACTIONS))`
  in the new test, the bonus test (line 138) and the lenient default (line 67), not `any()`. With `any()` the mock ignores the
  list, so the new test could not fail.
- **Bite:** put the three-action list back; the merger test must fail. Revert byte for byte and report the failing test name.
- Run and paste "Tests run" for `OpeningSuggestionsTest` and `OpeningSuggestionsIntegrationTest`, and `./mvnw validate`.

Report "W-586g g2 fix 1 built" with those lines, the bite result, and the lines the first report still owes: `ResponseContractTest`,
`RouteAccessIntegrationTest`, `ApiCollectionContractIntegrationTest`, `BrokerImportIntegrationTest`, and the plan's two bites.
