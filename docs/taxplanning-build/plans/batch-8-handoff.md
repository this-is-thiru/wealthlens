# Batch 8 — hand-off to Codex (W-586e part e3a; 2026-12-20)

Claude plans and reviews; Codex builds. Build **only** `plans/W-586e.md` § "Part e3 — openings as checkpoints", part
**e3a** (D-1450, C1 – C6 as recommended). e3b (the import start moving earlier) and W-602 (residual opening) have no plan: do not
build them. Not approved, do not build: W-582, W-598 – W-601.

**Before you start:** `git status` clean except `AGENTS.md`, `.DS_Store`, `.mcp.json` and Claude's uncommitted docs. Read the
whole e3 section and D-1450. Run Maven with your writable `-Dmaven.repo.local` under /private/tmp.

**Done already:** the red test (a V2 buy before an opening records today) and the scan (no existing test moves). Keep the red
test: it is C1's proof. §1.65 is written; do not edit the runbook.

**C3 + C4 are Revisions 1 – 3 (D-1451 – D-1453):** one transaction per ready key, after the import commits or on
`POST …/pending-trades/release`: (0) if `temporaryTransactionService.dueActions(user, stock, D, broker)` is not empty, write
nothing and restate the rows' reason naming the due action — never perform it; (1) `lateTradeRebuild.namePerformedActionsAfter(user,
key, earliest held row's date)`; (2) stage each held row in date order with no lot touched — the transaction, its pricing and the
charge side of P&L (a sale through the charge part of `recordSale`, split out; `recordSale` keeps calling both parts), a sale
priced from `HoldingRebuildDryRun`'s own reader; (3) compare the derived quantity at D from that reader, openings left out, with
the sum of the openings on D; (4) equal → void the openings (the flag only), one `HoldingRebuild`, rows RECORDED; (5) different or
any refusal → roll everything back, ledger names included, then restate the rows' reason in a separate transaction. The fixture
has 2 trade rows. Your write map is accepted; build from it. The sale-charge test reads P&L between step 2 and step 4 (D-1454).

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- **Test-only fixes are yours (D-1454):** a correction that only makes a planned test able to fail, keeping its intent, you
  make and list in the report. A change to design, a step or an expected figure still stops.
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
