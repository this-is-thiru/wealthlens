# Batch 7 — hand-off to Codex (W-586e part e2; 2026-12-20)

Claude plans and reviews; Codex builds. Build **only** `plans/W-586e.md` § "Part e2 — no match across a gap" (D-1445,
choices C1 – C5 as recommended), with C3 replaced by "e2 Revision 1" (D-1446). e1 is done (D-1440); e3 and e4 have no plan: do not build them. Not approved, do not build:
W-582, W-598 – W-601.

**Before you start:** `git status` clean except `AGENTS.md`, `.DS_Store`, `.mcp.json` and Claude's uncommitted docs
(`BACKLOG.md`, `DECISIONS.md`, `plans/W-586e.md`, `plans/batch-7-handoff.md`, `post-deployment-runbook.md`,
`CHECKPOINT.md`) — leave those as they are. Read the whole e2 section and D-1445. Write the plan's tests first and see each fail
on today's code.

**C3 is Revision 4 (D-1448); ignore Revisions 1 and 2:** the first holding family whose transaction commits writes the
file's period inside that transaction (`coveredPeriods.record` at the start of its `template.execute` callback). A per-upload flag
is set only after the transaction returns, so a retried or refused family's insert rolls back and the next family tries again. A file
with no families records after its rows, as today. Pass nothing down: `addImportedTradeV2`, `saleLots` and the replay read stored
coverage only. Use the tests in Revision 4. Run Maven with your writable `-Dmaven.repo.local` under /private/tmp.

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- Run only the classes you add or change, the unit tests that name a class you changed, and `./mvnw validate`. Also run the four
  classes the plan names as expected movers. No full tier and no `-Pbenchmark`; the integration tests run on the pipeline. Name
  every class that moved.
- A new field on a service is `null` in `@InjectMocks` tests with no compile error. Grep the tests of every service you change
  (`PortfolioService`, `RoundedUnitsSale`, `BrokerTradebookImport`, `PendingTradeRelease`, `HoldingRebuildDryRun`) and run
  them.
- The new refusal reaches V2 JSON sales and replays. Grep the tests for sales on a key that also records covered periods.
- No migration. The runbook entry (§1.64) is already written: do not edit it.
- **A new integration test copies its helpers from a class that already passes** (`CoveredPeriodsIntegrationTest`'s import with
  a stated period; `BrokerImportIntegrationTest`'s `setStart` through `HttpClient`). The report names the class each helper
  came from.
- Change no expected value the plan does not name. Leave `BACKLOG.md`, `DECISIONS.md`, `CHECKPOINT.md` and the plan's steps
  to Claude.
- **Do not commit and do not push.** No attribution line anywhere (no AI, Claude, Codex or Co-Authored-By).

**Report:** the files you changed; each class you ran with its `Tests run:` line; which new tests failed before the change, and
with what message; the plan's bite and its revert; the C3 transaction finding; anything you stopped on. End with "W-586e e2 built".
