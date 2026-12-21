# Batch 21 — hand-off to the builder (W-605; 2026-12-21; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it, and the repository's `CLAUDE.md` engineering standards apply. Build **only** `plans/W-605.md`
(D-1483, C1 – C3 as recommended). Not approved, do not build: W-582, W-598 – W-601.

**Before you start:** branch `m1.38` (PR #135); `git status` clean except `AGENTS.md` and `.DS_Store`. Read `plans/W-605.md` and D-1483.
Run Maven normally (`./mvnw`); if it cannot open `~/.m2`'s lock, add `-Dmaven.repo.local=/private/tmp/m2`. Integration tests need
Docker: `orb start`, then prefix with
`DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`.

**Build**
- **C1:** `backend/src/main/resources/application.yaml`, in the `spring.jpa` block: `open-in-view: false`, with a one-line comment
  saying why (each transaction gets its own persistence context; a shared one made every auto-flush check every row the request
  had touched, D-1478, D-1483). Confirm by `grep` that no other `application-*.yaml` (main or test) sets it; if one does, stop (R13).
- **C2:** in `BrokerTradebookImport`, remove both `entityManager.clear()` calls with their comments, the `EntityManager` field and its
  import; in `UnknownInstrumentHoldTest`, remove the `EntityManager` mock, its import and the constructor argument (test-only fix).
- Keep `ImportPersistenceContextIntegrationTest` as it is; update only its class Javadoc if it names the clears as the reason.
- Nothing else. No migration; do not edit the runbook, the benchmark or `api-collection`.

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- **Test-only fixes are yours (D-1454)**, listed in the report.
- Run, and paste **every** class's "Tests run" line in full, for: `ImportPersistenceContextIntegrationTest`, `UnknownInstrumentHoldTest`,
  `BrokerImportIntegrationTest`, `ArchitectureTest`, `WealthLensModulithTest`; and `./mvnw validate`. Name classes; no package globs.
  **Do not run a full tier or `-Pbenchmark`:** the pipeline runs them.
- **Bite:** with C2 in place, set `open-in-view: true` → `ImportPersistenceContextIntegrationTest` must fail (W-604 saw 12, 8 and 3).
  Revert byte for byte and paste the failure.
- Do not commit. Report "W-605 built" with the files changed, every test line, the bite and any test-only fixes.
