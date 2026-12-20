# Batch 11 — hand-off to the builder (W-602; 2026-12-20; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it, and the repository's `CLAUDE.md` engineering standards apply. Build **only**
`plans/W-602.md` (D-1462, C1 – C4 as recommended). Not approved, do not build: W-582, W-598 – W-601, W-586f, W-586g.

**Before you start:** branch `m1.38` (PR #134); `git status` clean except `AGENTS.md`, `.DS_Store`, `.mcp.json`. Read
`plans/W-602.md`, D-1462, and for the transaction you extend, `plans/W-586e.md` § Part e3 and D-1450 – D-1455. Run Maven normally
(`./mvnw`); if it cannot open `~/.m2`'s lock, add `-Dmaven.repo.local=/private/tmp/m2`. Integration tests need Docker: prefix
with `DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`.

**Where it goes:** `OpeningBackfill` already runs the checkpoint in one transaction per key (name applied actions, stage held
rows, compare, void, rebuild, mark RECORDED). Add the residual as a second outcome of that same transaction; do not write a second
transaction or call `SecurityMovementService.record` for the residual.

**Points to hold to**
- C1: `KEEP_RESIDUAL_OPENING` is answered only on a `BEFORE_OPENING` row; release-all and `canRetry` never apply it.
- C2: a refusal writes nothing and answers 400 with the reason (derived ≥ stated, derived 0, several openings on D, coverage
  short, an action due, a replay refusal).
- C4: total cost and charges scale by residual ÷ stated, rounded to the paisa; a unit cost is copied unchanged.
- No migration; do not edit the runbook. If `api-collection` lists pending-trade resolutions, add the new value there and say so.

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- **Test-only fixes are yours (D-1454):** a correction that only makes a planned test able to fail, keeping its intent, you make and
  list in the report. A change to design, a step or an expected figure still stops.
- Run the classes you add or change, **every unit test that names a class you changed** (e4's review found one missed), `OpeningBackfillIntegrationTest`,
  `PendingTradeIntegrationTest`, `BrokerImportStartIntegrationTest`, and `./mvnw validate`. Report each class's "Tests run" line.
  No full tier and no `-Pbenchmark`.
- Run the plan's two bites and revert each byte for byte.
- Do not commit. Report "W-602 built" with the files changed, test output, bite results and any test-only fixes.
