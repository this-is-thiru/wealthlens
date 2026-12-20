# Batch 8 — hand-off to Codex (W-586e part e3a; 2026-12-20)

Claude plans and reviews; Codex builds. Build **only** `plans/W-586e.md` § "Part e3 — openings as checkpoints", part
**e3a** (D-1450, C1 – C6 as recommended). e3b (the import start moving earlier) and W-602 (residual opening) have no plan: do not
build them. Not approved, do not build: W-582, W-598 – W-601.

**Before you start:** `git status` clean except `AGENTS.md`, `.DS_Store`, `.mcp.json` and Claude's uncommitted docs. Read the
whole e3 section and D-1450. Run Maven with your writable `-Dmaven.repo.local` under /private/tmp.

**First, the red test:** a V2 buy dated before an existing opening of its key. Report whether today it is recorded (a live double
count) or refused, before writing anything else. Then grep the tests for trades dated before openings and list the ones C1 will
move (likely `SecurityMovementIntegrationTest`, `HoldingsOpeningIntegrationTest`, `PendingTradeIntegrationTest`); stop and
report if any moves in a way the plan does not name.

**Transactions (D-1448's rule):** C4's retire — void the openings, record the held rows, rebuild — is one transaction, run after
the import's commit; a refusal rolls all of it back. Never let a figure commit apart from the fact it depends on.

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- Run only the classes you add or change, the unit tests that name a class you changed, and `./mvnw validate`. Also run the likely
  movers named above. No full tier and no `-Pbenchmark`; the integration tests run on the pipeline. Name
  every class that moved.
- A new field on a service is `null` in `@InjectMocks` tests with no compile error. Grep the tests of every service you change
  (`PortfolioService`, `SecurityMovementService`, `PendingTradeRelease`, `BrokerTradebookImport`, `HeldTradeService`) and run
  them.
- **A new integration test copies its helpers from a class that already passes** (`CoveredPeriodsIntegrationTest`'s import with
  a stated period; `BrokerImportIntegrationTest`'s `setStart` through `HttpClient`). The report names the class each helper
  came from.
- Change no expected value the plan does not name. Leave `BACKLOG.md`, `DECISIONS.md`, `CHECKPOINT.md` and the plan's steps
  to Claude.
- **Do not commit and do not push.** No attribution line anywhere (no AI, Claude, Codex or Co-Authored-By).

**Report:** the files you changed; each class you ran with its `Tests run:` line; which new tests failed before the change, and
with what message; both of the plan's bites and their reverts; the red test's answer (does a trade before an opening record today?); anything you stopped on. End with "W-586e e3a built".
