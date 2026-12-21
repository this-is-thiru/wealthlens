# Batch 19 — hand-off to the builder (W-604 p2; 2026-12-21; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it, and the repository's `CLAUDE.md` engineering standards apply. Build **only**
`plans/W-604.md` § Part p2 (D-1478, C1 – C3 as recommended). Not approved, do not build: p3, W-605, W-582, W-598 – W-601.

**Before you start:** branch `m1.38` (PR #135); `git status` clean except `AGENTS.md` and `.DS_Store`. Read `plans/W-604.md` § Part p2
and D-1478. Run Maven normally (`./mvnw`); if it cannot open `~/.m2`'s lock, add `-Dmaven.repo.local=/private/tmp/m2`. Integration
tests need Docker: `orb start`, then prefix with
`DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`.

**Build**
- `BrokerTradebookImport`: a `private final EntityManager entityManager` (Spring's shared proxy, `@RequiredArgsConstructor`), and in
  `record` (the group loop, `BrokerTradebookImport.java:412` onwards) `entityManager.clear()` after each group's attempt, after the
  `try`/`catch` so a refused group is cleared too. One short comment saying why: open-in-view keeps one context for the request, and
  each auto-flush would otherwise check every row of every earlier group (D-1478). Nothing else changes.
- `UnknownInstrumentHoldTest`: its explicit `new BrokerTradebookImport(...)` gains an `EntityManager` mock (test-only fix).
- New `backend/src/test/java/com/thiru/wealthlens/integration/ImportPersistenceContextIntegrationTest` (extends `AbstractIntegrationTest`):
  - a test-only `org.hibernate.Interceptor` whose `preFlush(Iterator)` keeps the largest count of `TransactionEntity` seen in one
    flush (a static counter, reset in the test), registered for this class through
    `spring.jpa.properties.hibernate.session_factory.interceptor` in a `@DynamicPropertySource`. If a property for one class would
    start a second Spring context that breaks `AbstractIntegrationTest`'s shared setup, stop and report (R13).
  - `importTrades_whenAFileHoldsThreeHoldings_keepsOnlyOneGroupsTradesInAnyFlush`: one Zerodha file (build it with
    `OpeningBackfillIntegrationTest.tradebook`, as `LongBackfillBenchmarkTest` does) of 3 stocks × 4 buys, no earlier trade, so 3
    groups and no rebuild. Expected: the largest count is at most 4. Without C1 it is 12.
- No migration; do not edit the runbook, `application.yaml`, the benchmark or `api-collection`.

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- **Test-only fixes are yours (D-1454)**, listed in the report.
- Run, and paste **every** class's "Tests run" line, in full, for: `ImportPersistenceContextIntegrationTest`, `UnknownInstrumentHoldTest`,
  `BackfillOrderIntegrationTest`, `BackfillRebuildRefusedIntegrationTest`, `BrokerImportIntegrationTest`,
  `BrokerImportPerKeyEquivalenceIntegrationTest`, `BrokerImportRoundTripIntegrationTest`, `BrokerImportStartIntegrationTest`,
  `CoveredPeriodsIntegrationTest`, `HeldTradeIntegrationTest`, `OpeningBackfillIntegrationTest`, `OpeningSuggestionsIntegrationTest`,
  `ResidualOpeningIntegrationTest`, `UnknownInstrumentIntegrationTest`, `ArchitectureTest`; and `./mvnw validate`. The last three
  reports reached review without these lines; a report without them is not a finished report.
- **Do not run `-Pbenchmark` or a full tier.** Claude runs the benchmark on the pipeline.
- **Bite:** remove the `clear()` call; the new test must fail (12, not at most 4). Revert byte for byte and paste the failure.
- Do not commit. Report "W-604 p2 built" with the files changed, every test line, the bite and any test-only fixes.
