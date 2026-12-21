# Batch 18 — hand-off to the builder (W-604 p1; 2026-12-21; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it, and the repository's `CLAUDE.md` engineering standards apply. Build **only**
`plans/W-604.md` § Part p1 (D-1476, C1 – C5 as recommended). Not approved, do not build: p2, W-582, W-598 – W-601.

**Before you start:** branch `m1.38` (PR #135); `git status` clean except `AGENTS.md` and `.DS_Store`. Read `plans/W-604.md` and D-1476.
Run Maven normally (`./mvnw`); if it cannot open `~/.m2`'s lock, add `-Dmaven.repo.local=/private/tmp/m2`.

**Files**
- `pom.xml` (the `benchmark` profile, line 536): `<argLine combine.self="override">-Duser.timezone=UTC ${benchmark.jvm}</argLine>`, and a
  `<benchmark.jvm></benchmark.jvm>` property so an unset value expands to nothing. Keep the comment on why there is no JaCoCo agent.
- `.github/workflows/cicd.yaml` (the `benchmark` job, line 227):
  - pass `-Dbenchmark.jvm=-XX:StartFlightRecording=filename=target/w604.jfr,settings=profile,dumponexit=true` (check where surefire's
    working directory puts `target/`: `backend/target/` when run with `-pl backend`);
  - after the run, append `jfr view --width 160 hot-methods` and `jfr view --width 160 allocation-by-site` of the recording to
    `$GITHUB_STEP_SUMMARY` inside a fenced block (`jfr` is on the setup-java JDK's `bin`);
  - an `actions/upload-artifact@v7` step, `if: always()`, named `w604-profile`, with `benchmark.log` and the recording.
- `LongBackfillBenchmarkTest`:
  - `registry.add("spring.jpa.properties.hibernate.generate_statistics", () -> "true")` in `databaseProperties`;
  - clear the statistics (`SessionFactory.getStatistics().clear()`, through an autowired `EntityManagerFactory` unwrapped to
    `SessionFactory`) right before the backfill upload, so the seed is not counted;
  - after the upload, log lines starting `W-604 ` (the job's summary greps `W-[0-9]+[a-z]? `): rows, elapsed ms, rows a second;
    prepared statements, entities loaded / inserted / updated, flushes, transactions; then the ten queries by total execution time
    (`getQueries()` with `getQueryStatistics(q).getExecutionCount()` and `getExecutionTotalTime()`), the query text cut to 160 characters;
  - the time per phase: the spy times each `rebuild` call (wrap the real call, sum the nanoseconds); log rebuild ms and the rest.
    If reading the file cannot be timed without production code, say so in the report and log only rebuild ms and the rest (C3 says no
    production timers).
  - keep every existing assertion and the W-586f line unchanged.
- No migration; do not edit the runbook, production code or `api-collection`.

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- **Test-only fixes are yours (D-1454)**, listed in the report.
- **Do not run `-Pbenchmark` or any tier on the laptop.** The benchmark runs on the PR pipeline only; Claude pushes it with
  `RUN_BENCHMARKS` set. Locally run only `./mvnw validate` and `./mvnw test-compile -pl backend -q`, and paste both results.
- No bites: this is a measurement (D-1476).
- Do not commit. Report "W-604 p1 built" with the files changed, the two local results pasted in full, and any test-only fixes.
