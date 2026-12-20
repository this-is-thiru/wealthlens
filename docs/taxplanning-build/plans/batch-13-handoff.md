# Batch 13 — hand-off to the builder (W-586f; 2026-12-20; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it, and the repository's `CLAUDE.md` engineering standards apply. Build **only**
`plans/W-586f.md` (D-1466, C1 – C5 as recommended). Not approved, do not build: W-582, W-598 – W-601, W-586g.

**Before you start:** branch `m1.38` (PR #134); `git status` clean except `AGENTS.md` and `.DS_Store`. Read
`plans/W-586f.md` and D-1466. Run Maven normally (`./mvnw`); if it cannot open `~/.m2`'s lock, add
`-Dmaven.repo.local=/private/tmp/m2`. Integration tests need Docker: prefix with
`DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`.

**Points to hold to**
- This item is tests. Do not change production code. If a planned test fails against the current code, that is a finding:
  stop and report it with the output (R13). Do not fix it.
- C2's benchmark is `@Tag("benchmark")` (like `BulkHistoryBenchmarkTest`), so the default build never runs it. **Never run
  `-Pbenchmark` locally** (owner rule; the guard hook blocks it): it runs on the PR pipeline with `RUN_BENCHMARKS=true`. The
  pass condition is the count, not the time. *(Corrected at review: this line first asked for a local run.)*
- Upload files through the real import route, as `BrokerImportIntegrationTest` does. Generate the files in the test; commit no
  large fixture.
- Compare by facts (quantity, cost, dates, source, gains), with `MoneyAssert` for money. Ids and audit times are not facts.
- Expected figures are worked out by hand in each test's Given, never copied from a run.

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- **Test-only fixes are yours (D-1454):** a correction that only makes a planned test able to fail, keeping its intent, you make and
  list in the report. A change to design, a step or an expected figure still stops.
- Run the classes you add, `BrokerImportIntegrationTest`, `OpeningBackfillIntegrationTest` and `./mvnw validate`. Report each
  class's "Tests run" line. No full tier.
- Run the plan's two bites and revert each byte for byte.
- Do not commit. Report "W-586f built" with the files changed, test output, the benchmark count and time, and the bite results.
