# Batch 12 — hand-off to the builder (W-603; 2026-12-20; agy builds, after W-602)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it, and the repository's `CLAUDE.md` engineering standards apply. Build **only**
`plans/W-603.md` (D-1463, C1 – C2 as recommended), and only once W-602 is built and reported. Not approved, do not build: W-582, W-598 – W-601, W-586f, W-586g.

**Before you start:** branch `m1.38` (PR #134), with W-602's changes still uncommitted beside yours is fine; say which files
are W-603's in the report. Read `plans/W-603.md` and D-1463. Run Maven normally (`./mvnw`); if it cannot open `~/.m2`'s lock,
add `-Dmaven.repo.local=/private/tmp/m2`. Integration tests need Docker: prefix with
`DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`.

**Points to hold to**
- C1 removes only `holdingKeyLock.holdFor(key)` from `BeforeOpening`; its check and outcomes stay.
- C2's re-check sits immediately after `holdingKeyLock.holdFor(key)` in `PortfolioService.record`, reuses the same check and
  outcomes, and must not change the lock order anywhere else.
- The forced-order test reads `pg_locks` to confirm the trade waits on the key lock; never a sleep.
- No migration; do not edit the runbook.

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- **Test-only fixes are yours (D-1454):** a correction that only makes a planned test able to fail, keeping its intent, you make and
  list in the report. A change to design, a step or an expected figure still stops.
- Run the classes you add or change, every unit test that names a class you changed, `CorporateActionConcurrencyIntegrationTest`,
  `HoldingRebuildConcurrencyIntegrationTest`, `SecurityMovementIntegrationTest`, `OpeningBackfillIntegrationTest`,
  `BrokerImportStartIntegrationTest`, `BrokerImportIntegrationTest` and `./mvnw validate`. Report each class's "Tests run" line.
  No full tier and no `-Pbenchmark`.
- Run the plan's two bites and revert each byte for byte.
- Do not commit. Report "W-603 built" with the files changed, test output, bite results and any test-only fixes.
