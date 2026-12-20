# Batch 15 — hand-off to the builder (W-586g g1; 2026-12-20; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it, and the repository's `CLAUDE.md` engineering standards apply. Build **only**
`plans/W-586g.md` § Part g1 (D-1468, C1 – C4 as recommended). Not approved, do not build: g2, g3, W-582, W-598 – W-601.
If batch 14 (the W-586f benchmark token fix) is not done yet, do it first and report it separately.

**Before you start:** branch `m1.38` (PR #135). Read `plans/W-586g.md` § Part g1 and D-1468. Run Maven normally (`./mvnw`);
if it cannot open `~/.m2`'s lock, add `-Dmaven.repo.local=/private/tmp/m2`. Integration tests need Docker: prefix with
`DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`.

**Points to hold to**
- C1: reuse `CoverageTimeline.blockingGaps` and `blockingGapBefore` exactly; do not write a second gap rule and do not parse
  reason text.
- C4: the route's answer type is the new `CoverageTimelineAnswer`; `CoverageTimeline` itself does not change. A response
  type names its fields (`ResponseContractTest`).
- `api-collection`: update the docs of the covered-periods request in the submodule; do not commit it.
- No migration; do not edit the runbook.

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- **Test-only fixes are yours (D-1454):** a correction that only makes a planned test able to fail, keeping its intent, you make and
  list in the report. A change to design, a step or an expected figure still stops.
- Run, and paste each class's "Tests run" line for: the classes you add or change; every unit test that names a class you
  changed; `CoveredPeriodsIntegrationTest`; `ApiCollectionContractIntegrationTest`; `ResponseContractTest`; and `./mvnw validate`.
  Claude does not re-run what you report, so a missing line is a missing check. No full tier, no `-Pbenchmark`.
- Run the plan's two bites, revert each byte for byte, and report the failing test names.
- Do not commit. Report "W-586g g1 built" with the files changed, the test lines, the bite results and any test-only fixes.
