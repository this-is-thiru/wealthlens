# Batch 10 — hand-off to the builder (W-586e part e4; 2026-12-20; agy builds, Codex is out of session)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md`
or `AGENTS.md` that disagrees with it, and the repository's `CLAUDE.md` engineering standards apply. Build **only** `plans/W-586e.md` § "Part e4" (D-1460, C1 – C3 as recommended). Not
approved, do not build: W-582, W-598 – W-602, W-586f, W-586g.

**Before you start:** `git status` clean except `AGENTS.md`, `.DS_Store`, `.mcp.json`. Read the e4 section and D-1460. Run
Maven normally (`./mvnw`); if it cannot open `~/.m2`'s lock, use a writable copy with `-Dmaven.repo.local=/private/tmp/m2`.
Integration tests need Docker: prefix with `DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock
TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`. Run every integration test you add; report its "Tests run" line.

**First, before code:** write to your report a list of every write a broker-import family makes (rows, held rows, coverage, the import-start move, late
rebuilds, corrections and the draft flags they publish), and confirm each is undone when C2's throw rolls the family back and is
made again on the re-run. Stop and report only if one is not.

**Points to hold to**
- C1 changes `clearStaleness` only; `DraftHoldingsChangedListener` is unchanged.
- C2 is the `BROKER_IMPORT` route only. A refusal on another route still lets the trade stand. `REFUSED_MOVED_LOTS` keeps
  refusing the row, as today.
- C3: `REBUILD_REFUSED` stays out of `canRetry` and `canRetryAfterCoverage`.
- No migration; do not edit the runbook.

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- **Test-only fixes are yours (D-1454):** a correction that only makes a planned test able to fail, keeping its intent, you make and
  list in the report. A change to design, a step or an expected figure still stops.
- Run only the classes you add or change, the unit tests that name a class you changed, `BrokerImportIntegrationTest`,
  `PendingTradeIntegrationTest`, the draft and computation tests that read `holdingsChanged`, and `./mvnw validate`. No full
  tier and no `-Pbenchmark`.
- Run the plan's two bites and revert each byte for byte.
- Do not commit. Report "W-586e e4 built" with the files changed, test output, bite results and any test-only fixes.
