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
