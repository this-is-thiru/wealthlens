# Batch 14 — hand-off to the builder (W-586f benchmark fix; 2026-12-20; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it, and the repository's `CLAUDE.md` engineering standards apply.

**One test-only fix (D-1454).** PR #135's benchmark job (run 50637490579) errored in
`LongBackfillBenchmarkTest.token`: "Failed to select a JWK signing key". The test signs with `MacAlgorithm.HS512`; the app's key
is HS256 (`auth/config/AccessTokenConfig`). Make the test mint its token exactly as `AbstractIntegrationTest.token` does (read
it; same header, claims and clock), or reuse that code without giving the class the `integration` tag. Change nothing else.

**Rules**
- Never run `-Pbenchmark` locally; the benchmark runs on the PR pipeline (Claude sets `RUN_BENCHMARKS` before that push).
- Run `./mvnw validate` and `./mvnw test-compile -pl backend`; report both.
- Do not commit. Report "W-586f benchmark fix built" with the diff.
