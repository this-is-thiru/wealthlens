# Batch 6 — hand-off to Gemini (W-585, W-597, W-596, W-591, W-586e part e1; 2026-12-19)

Claude plans and reviews; Gemini builds. The plans say "Codex": read that as you. W-586c is done (D-1430); do not touch it.

**Build in this order, one item at a time:**
1. `plans/W-585.md` (D-1431) — no migration.
2. `plans/W-597.md` (D-1432) — taxengine; the coverage gates (95% line / 90% branch outside `rules`) apply to new code.
3. `plans/W-596.md` (D-1433) — one migration.
4. `plans/W-591.md` (D-1434) — no migration.
5. `plans/W-586e.md` (D-1435) — **part e1 only**; e2 – e4 have no plan yet. *Done (D-1440).*
6. `plans/W-586d.md` (D-1441) — one migration (the next free number; V69 is the latest), both rule packs relocked with
   `docs/taxplanning-build/tools/run_relock.sh`, a coverage row and content section per `MODELLED` rule; runbook entry §1.63.
   *Done (D-1444).* Batch 6 is complete.

After each item: stop, report, and say "W-nnn built". Start the next only when the owner says so — Claude reviews and the owner
commits between items, so two items never share a working tree. Not approved, do not build: W-582, W-586d, W-598.

**Before each item:** `git status` clean except `AGENTS.md` and `.DS_Store`; read the whole plan and its D-row in `DECISIONS.md`;
write the plan's tests first and see each fail on today's code.

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- Run only the classes you add or change and the unit tests that name a class you changed, plus `./mvnw validate`. No full tier,
  no `-Pbenchmark`; write integration tests and leave them to the pipeline. If you change a taxengine type that `taxplanning`
  calls, run `WealthLensModulithTest` too.
- A migration takes the next free Flyway number when you build it (V67 is the latest today) and its description is appended to
  `FlywaySchemaBaselineIntegrationTest`'s list.
- A new field on a service is `null` in `@InjectMocks` tests with no compile error: grep the tests of every service you change and
  run them. A new refusal: grep the tests for the inputs it now refuses.
- A runbook entry, where the plan names one, takes the next free number (§1.61 today) with `(D-?)`; Claude fills the D-row.
- An `api-collection` request is a new file in the submodule, uncommitted; Claude commits it.
- **A new integration test copies its helpers from a class that already passes** (`BrokerImportIntegrationTest`'s `setStart`
  through `HttpClient` — a RestAssured PUT throws in this suite — and `importFile`; a parser's own test for a file's layout; the
  app's `Clock` for "today"), and the report names the class each helper came from. W-596's and W-591's could not run.
- Change no expected value the plan does not name. Leave `BACKLOG.md`, `DECISIONS.md`, `CHECKPOINT.md` and the plans' steps to
  Claude.
- **Do not commit and do not push.** No attribution line anywhere (no AI, Claude, Gemini or Co-Authored-By).

**Report, per item:** files changed; each class run with its `Tests run:` line; which new tests failed before the change and with
what message; the plan's bite and its revert; anything you stopped on.
