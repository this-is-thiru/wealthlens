## Plan for W-214, W-215, W-219, W-220 — the parked hygiene rows, checked against today's code

> Session 138 (2026-12-03). **Built — owner approved C1a C2a C3a.** Owner: "pick next item". Four Phase 5 rows parked behind
> the deploy gate by the session-43 review (D-429) and W-182 / W-183, each read against the code as it is now. One plan, one approval,
> one commit per item.

**What this batch is for (one sentence):** close the rows whose facts are gone, and finish the two whose defect is still there.

### 1. What is true today (read this session)

| Row | Claim | Today | Evidence |
|---|---|---|---|
| W-215 | dead members: `PortfolioService.addTransactionInternal`, `getStockEntities`, `StepUpSIPCalculator.calculateMonthlyRate`, `RestructuringEngine`, `RegimeAdvisor`, `HraExemptionCalculator` | **all gone** — none found in `backend/src/main` (the engines went with W-159, D-726) | grep, empty |
| W-220 | a seventh request-bound `@Document` without the no-arg binding | **superseded** — no `@Document` exists (MongoDB gone, W-337); `RequestContractTest` (W-206) refuses any route that reads its body into an entity | grep `@Document`: only `@Documented`; `architecture/RequestContractTest.java` |
| W-214 | two untracked TODOs | **half done** — `CorporateActionService`'s is gone; `AssetEntity.java:116` "TODO(W-214): Remove this as we use orderTimeQuantity" remains on `orderExecutionTime` (`Instant`, column `assets.order_execution_time`, `V9__portfolio.sql:24`). Nothing in `src/main` sets it: `AssetRequest.asAsset` does not, a bonus copies the first lot's (null). It reaches callers only as `AssetResponse.orderExecutionTime` (`AssetResponse.java:42`, copied by `TJsonMapper.copy`). A lot's execution times live in `orderTimeQuantities` | grep; `PortfolioQueryService.java:60`, `:117`; `PortfolioController.java:96` |
| W-219 (a) | `CoverageCitationTest` says its baseline "may only shrink" but compares it as an exact set | **still true** — the exact set fails a new mismatch that is *not* listed, but a new mismatch added together with its entry passes; nothing caps the count (today 96 `listed`, 0 `orphaned`) | `CoverageCitationTest.java:30`, `:50`; `CheckstyleBaselineTest`'s `MAXIMUM_BASELINE_ENTRIES` is the shrink-only pattern |
| W-219 (b) | `UnusedPrivateFieldTest` skips every private instance field initialised with a literal, read or not | **still true** — `isConstantVariable` returns true on the declaration alone; the class Javadoc names two blind spots, not this one | `UnusedPrivateFieldTest.java:92` – `:104` |

### 2. Choices for the owner

- **C1 — W-214's field.** (a, recommended) **Remove it:** `AssetEntity.orderExecutionTime`, `AssetResponse.orderExecutionTime` (null in
  every answer), and the column, dropped by `V24`; a runbook entry with a read-only precheck on dev, staging and prod — rows with a
  value must be 0 (a lot copied from MongoDB may carry one); any row stops the deploy, as W-373's §1.14. (b) Remove the Java and
  response fields, keep the column. (c) Keep the field; delete the TODO and say why.
- **C2 — W-219 (a).** (a, recommended) **Cap each list at today's count** (96 / 0) as `CheckstyleBaselineTest` does, lowered in the change
  that removes an entry. (b) Correct the Javadoc and `_note` to say "exact set" and drop "may only shrink".
- **C3 — W-219 (b).** (a, recommended) **Check from source:** a literal-initialised field counts as read only if its name occurs again in
  its file, as the static-constant half already does (`occurrences` > 1). (b) Name it as a third blind spot in the Javadoc.

**W-215, W-220:** closed with no code — rows removed, D-rows citing the greps above.

### 3. Build, tests, verify

- C1a: entity, response, `V24__drop_asset_order_execution_time.sql` (`DROP COLUMN IF EXISTS`); `FlywaySchemaBaselineIntegrationTest` and
  `ResponseContractTest` move if they name the column or field (grep at build). `PortfolioExportColumns` reads the transaction's time
  (`:108` – `:109`), so the export is unchanged.
- C2a / C3a: each guard proven by a deliberate violation (an added baseline entry; an unread `private final String` with a literal), then
  reverted byte-identical. If C3a finds a field today's check let through, it is listed for you, not fixed silently.
- Verify: `UnusedPrivateFieldTest`, `CoverageCitationTest`, `ArchitectureTest`, `CheckstyleBaselineTest`, `FinishedPlanTest`,
  `CoverageBacklogTest`; integration `PortfolioIntegrationTest`, `FlywaySchemaBaselineIntegrationTest`, `ApiCollectionContractIntegrationTest`.

**Five roles.** Architect: no module or dependency change; C1a is a schema change with a precheck. Product: a lot's answer loses an
always-null `orderExecutionTime` (api-collection examples checked). Engineer: dead weight removed; guards made to do what they say.
Testers: each guard red first; manual — the precheck only.

**Post-deployment actions (R15):** C1a only — runbook §1.15: before the release, on dev, staging and prod,
`SELECT count(*) FROM wealthlens.assets WHERE order_execution_time IS NOT NULL;` must be 0; after, the column is gone
(`information_schema.columns`). V24 rides the same release as V23.

**NOT doing:** `TransactionEntity.orderExecutionTime` (set and read); any other parked row.

### Build record (session 138)

- W-215 → D-1176, W-220 → D-1177: closed, no code.
- W-214 → D-1178: fields removed, V24, runbook §1.15. Green: `FlywaySchemaBaselineIntegrationTest` 6, `PortfolioIntegrationTest` 44,
  `ApiCollectionContractIntegrationTest` 1.
- W-219 → D-1179: cap at 96 / 0; literal fields need a getter or a second mention (the getter added at build: the source-only check
  flagged `LoginResponse.tokenType`, read through Lombok). Both probes red, then reverted. Green: `UnusedPrivateFieldTest` 2,
  `CoverageCitationTest` 3, `ArchitectureTest`, `CheckstyleBaselineTest`, `FinishedPlanTest`, `CoverageBacklogTest`, `ResponseContractTest`,
  `NotIncludedWaitsTest` 42; `validate` clean.
