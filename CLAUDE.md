# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

WealthLens — a Spring Boot 4 + Spring Modulith portfolio tracker for the Indian stock market (transactions, corporate actions, P&L, broker/AMC charges, tax planning), backed by PostgreSQL (Spring Data JPA, Flyway, a schema per module). Single deployable JAR.

Java 25, Maven (one `pom.xml`, `src/` at the root), Lombok, Log4j2, Spring Security + JWT, Apache POI (Excel), Flying Saucer (writes PDFs) + PDFBox (reads them), Thymeleaf.

## Engineering standards — apply to every line, in every module

These are not per-feature. They apply to any change in this repository, by anyone, and they
override convenience. Where the build enforces one, the enforcing check is named.

### 1. Truth — never state what you have not checked

- **Every name you use must already exist.** Before referencing a type, method, constant, enum value, config key, endpoint, file or library API, find it (`grep`/`find`/read the file). Before inventing one, confirm nothing equivalent exists. Enum constants are as likely to be imagined as types.
- **Every claim carries its evidence.** A code claim cites `path:line` you actually read. "Tests pass" means you ran them and can paste the output. A number, rate, date, legal section or form reference is copied from a cited source, never recalled.
- **Unknown is an answer.** If a fact cannot be verified, say so and stop; do not fill the gap with something plausible. A plausible wrong answer is the most expensive defect in this codebase.
- **Report what happened, not what was intended.** Failed, skipped and partial work is reported as such, with the output.

### 2. Scope — no slop

- **Do what was asked, and nothing else.** No drive-by refactors, no extra features, no "while I'm here". Anything else worth doing is written down as a proposal, not done.
- **No speculative code.** No interface with one implementation unless it is a decided seam; no parameter, field, flag, overload or config option without a current caller; no generality for a case that does not exist yet.
- **No dead weight.** No unused imports, methods, fields or classes; no commented-out code; no `TODO`/`FIXME` without a tracked id (e.g. `TODO(W-061)`).
- **Comments say *why*, never *what*.** Delete any comment that restates the code. Javadoc on public types states the contract and the reason the type exists.
- **Nothing silent.** No `catch (Exception|RuntimeException)`, no swallowed exception, no default returned in place of a failure, no `null` passed across a boundary to mean "absent" (use `Optional` at boundaries, empty collections inside).

### 3. Naming

- **A name states the domain concept, not the mechanism.** Classes are nouns (`SlabLadder`, `ComputationReceipt`); methods are verbs or questions (`apply`, `isResident`); booleans read as predicates (`is`/`has`/`can`/`should`).
- **Banned as class-name suffixes in new code:** `Helper`, `Util`/`Utils` (outside `shared/util`'s existing `T`-prefixed classes), `Manager`, `Impl`, `Data`, `Info`, `Processor`, `Common`, `Misc`. If the only name you can find is generic, the responsibility is not yet understood.
- **One word per concept, repo-wide.** Before naming something, search for the existing word and reuse it; never introduce a synonym. Two classes with the same simple name in different modules are a defect.
- **No abbreviations** except established domain terms (PAN, HRA, TDS, ITR, NPS, DA, LTCG). Units and scale in names where a number is ambiguous (`ratePercent`, `amountRupees`).
- **Tests:** `@Test` methods are named `methodName_whenCondition_expectedResult` — enforced by Checkstyle `methodNameTest` on `@Test`, `@ParameterizedTest`, `@RepeatedTest` and `@TestFactory` methods (helpers keep their own names; files that predate W-497 are grandfathered in `checkstyle-suppressions.xml`) — with `// Given` `// When` `// Then`, which is a review convention, not a build check.
- **Commits:** `<scope>: <imperative verb> <what> — <why>`; the subject says what changed, never a slogan.

### 4. Design

- Small units: a method is at most 60 lines, a class has one reason to change, more than 7 parameters means a missing type — the same limits Checkstyle enforces (`MethodLength` 60, `ParameterNumber` 7; D-288).
- Immutable by default: records for values, `private final` fields, defensive copies of collections.
- Fail fast and loudly at the boundary; validate once, on the way in.
- Dependencies point one way; a new cross-module import needs the `allowedDependencies` change and a reason.
- Money in the tax modules is `Money`, never `double`/`float`/`long`; nowhere may money be compared with a bare `assertEquals`.
- **Everything extendable — facts, not rules.** Models and read-models publish facts (dates, events, modes, amounts),
  never a flag or label derived from today's law (`acquiredBeforeX`, `isEligible`, a term computed from a fixed
  threshold). Every legal date, boundary, rate or qualifying list is tax-year-versioned rule data on the tax side,
  never a Java constant, `if` or `switch`, so a law that changes, lapses and returns is new data, not new code. Open
  categories pass through as themselves (carry the `CorporateActionType`, don't collapse it into a catch-all).
  Existing violations are listed in `docs/taxplanning-build/reviews/2026-10-21-law-in-code-audit.md`
  (`W-088l`), each placed as a row; a new one is a defect.
- **One fact, one source.** How a user's shares came and went is read from `HoldingLedger` (trades, security movements, custody
  transfers), never from `TransactionRepository` alone, which holds trades only. A new kind of entry is a new case of the sealed
  `HoldingEntry`, switched on with no `default`; a sum nobody recorded is said to be not recorded, never zero (W-540q11;
  `ArchitectureTest.only_listed_classes_read_trades_alone`, `HoldingEntriesIntegrationTest`). What a stock is (type, kind, ISINs, exchange and
  broker codes, a bond's facts, maturity) is read from `InstrumentService` and `InstrumentAliasService`, never restated by a table, request
  or constant; a new column naming a stock links to `portfolio.instruments` (W-650; `InstrumentLinksIntegrationTest`).

### 5. Tests

- Expected values are derived **independently of the code** (from the source, by hand, shown) — never by running the implementation and copying its output.
- A test must be able to fail: a new guard or rule is proven by a deliberate violation, then reverted.
- Every behaviour change has a test that fails without it. Never weaken or delete an assertion to make a build pass.

### 6. Operations — every one-time action is written down

- **Where:** one deploy runbook, `docs/taxplanning-build/post-deployment-runbook.md`, for every change in any module:
  tax planning, the charge engine and the trade ledger (W-176, D-379). It holds, in order, what a database needs
  because of a change: prechecks, startup runners to confirm, clearing, seed calls, data corrections, flags, recurring
  operations.
- **Same commit:** a change that needs any of these adds its entry there in the same commit, or it is not done.
  Each entry gives when, who, the exact command, a read-only check before and after, whether a second run is safe,
  and the way back (backup first for any write to stored data).
- **The owner runs it:** a Claude Code session never runs anything against a real database. It writes the command;
  the owner runs it and the result goes into the runbook's run log.
- **Idempotent, and removed after use:** every such operation can be run again — including after a run that failed
  part-way — and either completes the work or changes nothing, proven by a test. One meant to run once gets a
  removal ticket (backlog row and tracker issue) when it is introduced, done once its run is logged for every
  database.

## Commands

```bash
# Build (skip tests)
./mvnw clean install -DskipTests

# Run the app (default profile → dev's PostgreSQL, -Dspring-boot.run.profiles=staging|prod for the others; needs DATABASE_URL, DATABASE_USERNAME, DATABASE_PASSWORD, JWT_SECURITY_KEY, PRIVACY_CONTACT)
./mvnw spring-boot:run

# All tests (unit + integration; integration needs Docker)
./mvnw test

# Unit tier only — no Docker, ~160 tests in ~7s. The fast inner loop.
./mvnw test -Punit

# Integration tier only (module-level tests against Testcontainers PostgreSQL)
./mvnw test -Pintegration

# Mutation testing — scoped to the calculation engines only
./mvnw test-compile org.pitest:pitest-maven:mutationCoverage -Pmutation

# Performance budgets (PRD §5 N1 – N3; W-143) — machine-dependent, so never in the default build; no coverage agent
./mvnw test -Pbenchmark

# Single test class / single method
./mvnw test -Dtest=PortfolioServiceTest
./mvnw test -Dtest=PortfolioServiceTest#addTransaction_whenBuy_createsAsset

# Full local equivalent of CI: every check once, both tiers, the coverage gates, the HTML test report
./mvnw clean verify
# → target/reports/surefire.html

# Format — spotless:check runs in `validate` and fails an unformatted build; apply fixes it
./mvnw spotless:apply
```

### Build gotchas

- **A failing test now fails the build.** `maven.test.failure.ignore` defaults to `false`; CI passes `-Dmaven.test.failure.ignore=true` so its reports are always uploaded. **CI runs both tiers in parts, side by side** (W-420, W-869): `unit` in two (`-Punit`; the first part alone checks format and Checkstyle and builds the jar) and `integration` in four (`-Pintegration`), each part's classes dealt out by file name by `.github/scripts/test-part.sh`, so a new class needs nothing; then `gate`, which merges the parts' JaCoCo data (`jacoco:merge@merge-tiers`), applies the four coverage checks to it, fails when a test class has no report (`check-every-test-class-ran.py`) and runs the surefire-XML gate (`failures="[1-9]"` / `errors="[1-9]"`) — what fails the pipeline — writes the HTML test report (Surefire's own, W-674), and builds the image (pushed from `master` only).
- **Claude Code sessions run every test on GitHub, trials included** (W-611, D-1532): `.github/workflows/probe.yaml` runs on a push to a `probe/<name>` branch and runs only the classes named by the commit message's line `Probe-tests: FirstTest,SecondIntegrationTest#method`; no list, or a package pattern, is refused, and a named class that did not run fails. It skips format and Checkstyle, which stay the pull request's. The repository is public: a probe never carries a broker file, a real trade or a secret. Delete the branch once its run is read.
- **Integration tests require Docker** and are tagged `integration` via `AbstractIntegrationTest` (Testcontainers `postgres:18`, started with `max_connections=400` since every class shares it). They still run by default; use `-Punit` to exclude them for a fast loop or when Docker is unavailable.
- **Tests run in parallel by class** (`src/test/resources/junit-platform.properties`); methods within a class share a thread. `AbstractIntegrationTest` is `@Isolated` — every integration class runs alone, because its `serverUrl` and `client` (Spring's `RestTestClient`, W-672) are static and all integration classes share one PostgreSQL container. Do not remove that annotation.
- **Coverage** is measured by JaCoCo (`target/site/jacoco/`). The `check` gates run at `verify` and are scoped where they are meant to bite rather than failing globally: `com.thiru.wealthlens.portfolio.charges.engine*` at 90% line / 85% branch; `tax.engine` outside `rules` at 95% line and `tax.engine.rules` at 90% line (`DR 07` X5.5), with **branch minimums at X5.5's 90% and 85%** (W-144 measured 81% and 76%; W-240a – d closed the gap) — never lower them. `-Pmutation-taxengine` holds the cap shapes and marginal reliefs to a 90% PIT score (100% at W-144).
- **Money is never asserted with a bare `assertEquals`.** Use `com.thiru.wealthlens.testsupport.MoneyAssert` — exact double comparison on rupee amounts is a latent failure.
- **`ArchitectureTest`** encodes the conventions below as ArchUnit rules (no field injection, controllers do not reach repositories, snake_case `@Table` and `@Column` names, no console printing, no JUnit `assertEquals` on a `double` in tests — W-496). Introducing a violation fails the build.
- **Checkstyle fails the build** (14.x, `validate`, main and test sources) with the rule set in `config/checkstyle/checkstyle.xml` — the enforced half of "Engineering standards". Code that predates it is listed in `config/checkstyle/checkstyle-suppressions.xml` between the `BASELINE` markers; that list may only shrink (`CheckstyleBaselineTest`). Fix a violation rather than suppressing it. `ArchitectureTest` adds the naming rules (no generic class suffixes, no duplicate simple class names).
- **Docs:** `docs/README.md` is the index. Decisions (D-rows) and blockers live in `docs/taxplanning-build/DECISIONS.md`; `BACKLOG.md` lists every open item (an item not in it is finished) and `CHECKPOINT.md` where the work stands; earlier tracking is in git tags `docs-history-m1` – `docs-history-m6`.
- **`FinishedPlanTest` fails the build** when a plan in `docs/taxplanning-build/plans/` belongs to a finished item — not in `BACKLOG.md`, or marked `D` or `—` there — but still has an open `- [ ]` step that does not say "not taken" (W-200, D-399, W-435). Tick the step with the commit that did it, or mark it "not taken" with why.
- **The commit gate checks standards, not tests:** `.claude/hooks/pre-commit-gate.sh` runs `./mvnw validate` (Checkstyle and `spotless:check`, a few seconds) before any `git commit` from a Claude Code session and blocks it on failure; `.claude/hooks/pre-commit-gate-test.sh` tests it. It runs no test — the pipeline runs every tier, so a failing test is found there (W-267, D-534). `.claude/hooks/unit-tier.sh` runs the unit tier by hand at low priority (JUnit parallel factor 0.5).
- A library the Spring Boot parent does not manage has its version as a property at the top of `pom.xml`.

## Architecture

### Spring Modulith boundaries

Modules live under `com.thiru.wealthlens.<module>`, each with a `package-info.java` carrying `@ApplicationModule(type = …, allowedDependencies = {...})`. `WealthLensModulithTest.modulithStructureIsValid()` runs `ApplicationModules.verify()` — **any new cross-module import must be added to the consuming module's `allowedDependencies` or this test fails.**

| Module | Allowed dependencies |
|---|---|
| `shared` | none: a library |
| `identity` | `shared` — **CLOSED**; exposes only its named interfaces `erasure`, `retention`, `audit` (W-692) |
| `portfolio` | `shared`, `identity :: erasure` — **CLOSED**; exposes only its named interfaces `holdings`, `instruments`, `gains` (W-693) |
| `tax` | `shared`, `identity :: *`, `tax.engine :: *`, `portfolio :: *` — **CLOSED** |
| `tax.engine`, a module inside `tax` | `shared` — **CLOSED**; exposes only its named interfaces `api`, `input`, `money`, `id` |

`identity` holds sign-in (`identity.auth`) and the privacy duties (`identity.privacy`, W-679). `portfolio` is the domain center; corporate actions (`portfolio.event`), charges (`portfolio.charges`), the calculators (`portfolio.calculator`) and the upload template (`portfolio.template`) are packages of it (W-675, W-677). `portfolio.charges.engine` uses only the portfolio's enums and instrument lookups (`ArchitectureTest.charge_engine_reads_only_kinds_and_instruments`). `shared` uses no module (W-691): a class only one module uses lives in that module. `shared` alone is `OPEN`, since a library is used whole. `tax` holds `tax.planning` and, as a module of its own inside it, the calculation `tax.engine` (W-690); both, `identity` and `portfolio` are `CLOSED` (D-048, W-692, W-693): other modules see only a closed module's declared **named interfaces** (`@NamedInterface` on a sub-package's `package-info.java`, or on a type with `propagate = false`, without which every type it refers to is published too; consumers write `"tax.engine :: *"`). The rules vocabulary lives at `tax.engine.rules` and may not depend on the rest of `tax.engine` (`ArchitectureTest.rules_do_not_depend_on_the_runner`). Tax-planning design and build docs: `docs/taxplanning-design/00-BRIEF.md`, `docs/taxplanning-build/`.

`portfolio` is sorted by topic first (W-678): `trade`, `importing`, `instrument`, `holding`, `profitloss`, `export`, `event`, `charges`, `calculator`, `template`; a new class goes in its topic's folder.

Within every module, and every topic of `portfolio`: `controller/` (no business logic) → `service/` (`@Transactional`) → `repository/` (Spring Data JPA) → `entity/` + `dto/`.

### Cross-cutting behaviour to know before debugging responses

- **Responses are plain JSON, the same in tests and production** (W-359a): no wrapper. **Every error is RFC 9457 `ProblemDetail`** (`application/problem+json`: `status`, `title` = the status's reason, `detail` = the message, `instance` = the path), built by `shared/exception/ControllerAdviser`. Actuator serves only `/actuator/health` (and its readiness probe), for `SUPER_USER`. The OpenAPI spec, generated from the controllers by springdoc, is `GET /api/v1/admin/docs/openapi` for `SUPER_USER`, with no Swagger UI, since a browser cannot carry the token (W-359b); `shared/web/ApiDocs` keeps `@CallerEmail` out of it and documents a page as `page` and `size`. **Logs** (W-358d1): every answer carries `X-Request-Id`, an id the app makes (`shared/web/RequestIdFilter`, first of all filters); every line logged while serving that request prints it, and `privacy_processing_log` rows store it as `request_id`; `logback-spring.xml` writes every email as `[email]` and every PAN masked, in messages and stack traces (`EmailLogMaskTest`, `PanLogMaskTest` read the shipped file). `ApiCollectionContractIntegrationTest` fails the build when an api-collection request names a route, or a body field, the spec lacks — so the pipeline checks out the submodule.
- **Every `@RequestBody` is `@Valid`** (W-358d4, `RequestValidationTest`); a constraint on the request type refuses a missing field as a 400 naming it. Checks that belong to the domain stay in the services.
- `shared/exception/ControllerAdviser` maps `IllegalArgumentException` → 400, and a request Spring could not bind to the caller's status: a value of the wrong type or a missing parameter, upload or unreadable body → 400, a wrong method → 405, a wrong content type → 415 (W-263). A trade that collided with another on every attempt → 409 (`TradeCollisionException`; `TradeCollisionRetry` runs a trade again on an optimistic-lock failure, a lock timeout or deadlock, or a create that raced another on `pnl_user_year_idx`, W-269). Everything else → 500. A tax year no pack ships for is an `IllegalArgumentException` from `tax.engine`'s `TaxLaw`; `PackValidationException` stays a malformed pack, 500. `BadRequestException extends IllegalArgumentException`. Messages are human-readable strings, never codes.
- **Every route is `/api/v1/{public|me|admin}/{module}/…`** (W-358c1, D-855): `shared/web/ApiZones` adds the prefix from the controller's zone annotation (`@PublicApi`, `@MeApi`, `@AdminApi` — exactly one per controller, `ApiZoneTest`) and its package's module (`auth`, `charges`, `corporate-actions`, `finances`, `templates`, `portfolio`, `privacy`, `tax`; `shared.settings` is `settings`, W-403; `shared.overview` is `overview`, W-808). A `/me` route takes its user from the token (`@CallerEmail`), never from the path; an admin route acting on one user names them (`/users/{email}/…`). `AuthConfig`: `/api/v1/public/**`, `/privacy` (the notice as a page, W-247) and `/error` (where a refusal is rendered, W-359a) are open; `/api/v1/me/**` needs a login; `/api/v1/admin/**` and `/actuator/**` need `SUPER_USER`; **anything else is denied** (W-358a). `RouteAccessIntegrationTest` reads every route the app serves and fails the build if one sits outside the zones, answers without a login outside public, lets a user's token through on admin, or names a user under `/me`.
- Spring's resource server reads the access token (W-358b): `identity/auth/config/AccessTokenConfig` holds the JWT encoder and decoder (HS256 on `app.security.key-secret`, a key id from the key's thumbprint, the expiry on the app's `Clock`, a held account refused at once), roles and sign-in factors in the `authorities` claim. Sessions are stateless; an access token lasts 15 min (`AccessTokens`); sign-in also returns a `refresh_token` (`RefreshTokens`, collection `refresh_tokens`: SHA-256 hash only, 14 days from the sign-in, rotated by `POST /api/v1/public/auth/token/refresh`, a reused token ends its whole family, ended by `POST /api/v1/public/auth/logout`, a password change and erasure); a public path ignores the `Authorization` header. A password is taken only at sign-in: HTTP Basic is off (W-361). Guessing is limited (W-358d2, `SignInAttempts`, settings `app.auth.sign-in-limit`): 5 failed sign-ins for one address from one client in 15 minutes, or 30 calls from one client to `/api/v1/public/auth/**`, answer 429 with `Retry-After`; the integration profile raises the per-client limit, since every test class calls from 127.0.0.1. Registration answers a taken and a held address alike ("This email cannot be registered"). Passwords are stored as labelled Argon2id (`InvestmentTrackerConfig.passwordEncoder`, W-358d3); a BCrypt hash stored before is read and rewritten at its owner's next sign-in (`UserDetailsServiceImpl.updatePassword`), and no other stored form signs anyone in.

### Domain rules that are not obvious from the code

**Transaction flow** — no trade is held back for a corporate action (W-540d3c). A split, bonus or demerger (`FILTERABLE_CORPORATE_ACTIONS`) due on or before a trade's date and not yet performed for that user and broker is performed first, in the trade's own transaction (`PortfolioService.applyDueActions` publishes `CorporateActionsDue`), so an action that fails refuses the trade. A trade the app cannot settle alone, such as one whose stock is not on file, waits in `portfolio.pending_trades` for an answer: `GET /api/v1/me/portfolio/pending-trades`, `POST …/{id}/resolution`, `POST …/release`. The routes `/temporary-transactions` and `/held-trades` were removed by W-540m and answer 404; `source_temp_transaction_id` and `trade_flow` stay on older rows as facts.

**One buy/sell flow: V2.** `addTransactionV2` (`POST /api/v1/me/portfolio/transaction/v2`, `PortfolioController`) is the only trade flow; the template upload, a broker import and an answered held trade all go through it. V1 (`POST …/transaction`, same-day lot merging, an unpriced sale) was removed by W-416c (D-1193) and that route answers 404. Note the prefix: `/api/v1/me/portfolio/transactions` is `TransactionController`, which only *reads* transactions. V2 creates a separate `AssetEntity` per buy (no same-day lot merging), prices the trade first and makes the computed total the lot's cost, hands the computation to the P&L charge summary, and sells via `findEligibleHoldingsForSell(...)` FIFO over lots with `transactionDate ≤ sellDate`, pricing the sale. Lots V1 stored are sold by V2 unchanged.

**Corporate actions** are processed per calendar quarter. `applied_corporate_actions` records each action performed per user, broker and holder. A row can have no holder when no lots existed or V49 backfilled it.

**Broker charges** — a **rules engine**, not fixed columns. A `ChargeScheduleEntity` (rate card) is validity-windowed per broker and scoped by asset type, kind of instrument, segment, exchange and plan; it holds a list of `ChargeRule`s, each with a `ChargeBasis` (TURNOVER, FLAT, PER_UNIT, SLAB, SCOPED_FLAT, DERIVED, FORMULA) served by one calculator. `ChargeScheduleResolver` picks the card by specificity, `ChargeEngine` evaluates the rules in order, and `UserChargeService` records a `UserChargeEntity` per transaction — one row keyed uniquely on `{email, transaction_id}`, carrying both the ordered `lines` and a `amount_by_code` map. Charge codes are validated against a seeded `charge_catalogue`, and a code is the key of `amount_by_code` (table `user_charge_amounts`), so `ChargeCodes` restricts it to `[A-Z][A-Z0-9_]*`. Scheme-level charges (mutual-fund exit load) live on `ChargeInstrumentEntity` and apply **per FIFO lot**. AMC bills from `charge_accounts` via `POST /api/v1/admin/charges/amc/impose`. Seed data is JSON under `resources/data/charges/` and enters a database only through `POST /api/v1/admin/charges/seed` (`SUPER_USER`) — never at startup.

**Charge engine** — always on (W-442, D-1069): the trade path prices and records every trade, a buy's lot costs the computed total when the engine has a figure (else the charges entered), and simulate, the AMC due list and impose always answer. A database with no rate cards prices every trade `NO_SCHEDULE` and `ChargeReadinessAuditor` warns at start: seed first (`POST /api/v1/admin/charges/seed`; the steps are deploy runbook §1B in tag `docs-history-m2`).

**P&L** — `ProfitAndLossEntity` carries two parallel hierarchies: capital gains (`RealisedProfits → FinancialReport → MonthlyReport → FortnightReport`) and charges (`RealisedProfits → YearlyChargeSummary → MonthlyChargeSummary → half-month buckets`). The charge side is keyed by charge code rather than by fixed columns, so adding a charge is a data change; it is written only when a computation is handed in, which is the V2 flow.

**Tax planning** (`tax.planning`) — the `/api/v1/me/tax/**` flow: taxpayer profiles and their family, employers, landlords, lenders and bank accounts (`profile/`), tax-year workspaces and filing drafts (`workspace/`), and computations, the regime comparison, the optimiser and the PDF report, computed by `tax.engine` from its rule packs (`compute/`). The older salary-profile flow under `/tax-planning/user/**`, its seeded policies (`data/tax-policies/`), engines, restructuring advice and PDF were removed by W-159 (D-726); `/api/v1/admin/tax/**` holds only the Gazette watch and the tax jobs run on request (`POST /api/v1/admin/tax/jobs/{name}/run`, W-336 — the jobs ship off while the app is local).

## Conventions

- `@RequiredArgsConstructor` for DI; injected fields are `private final`. No hand-written constructors.
- **No route answers with a stored `@Entity`** (W-358c2, `ResponseContractTest`): a response type names its fields, so nothing stored only for the app — `auditMetadata`, internal keys — reaches a caller; nor does a route read its body into one (W-206, `RequestContractTest`): a request type names what a caller may send.
- **A list that grows answers a page** (W-358c3b): Spring's `Pageable` in, `PagedModel` out (`{"content", "page"}`), 50 by default, at most 200 (`spring.data.web.pageable`); the order is fixed by the service, newest first unless the list has its own.
- Services: `@Service @Log4j2 @Transactional @RequiredArgsConstructor`. Entities: `@Entity @Table @EntityListeners(AuditingEntityListener.class) @Data @AllArgsConstructor @NoArgsConstructor`, fields `@Column`. DTOs: `@Data @NoArgsConstructor @ToString`; avoid `@Builder` on request DTOs.
- PostgreSQL: tables and columns are `snake_case` (`@Table(schema = "portfolio", name = "transactions")`, `@Column(name = "stock_code")`), each table in the schema named after its module, `identity`, `portfolio` or `tax` (W-399, W-694; `ArchitectureTest`), `wealthlens` holding only Flyway's history, made by Flyway (`resources/db/migration/<module>/V<n>__….sql`; the app checks the schema at start, D-963); id via `@Id`; entities embed `AuditMetadata` (`@Embedded`). Prefer Spring Data derived queries (`findByEmailAndStatus`).
- REST paths lowercase-hyphenated, under a zone and module (`/api/v1/me/portfolio/…`); a user's own data is reached through `/me`, never an email in the path. Dates `yyyy-MM-dd` via `@JsonFormat`. A datetime a route answers is UTC with `Z`, `yyyy-MM-dd'T'HH:mm:ss'Z'`, written by `shared/config/WireTimeFormat` for every `LocalDateTime` and `Instant` (no `@JsonFormat` on a response's datetime; a front end shows it in `GET /api/v1/public/settings/time-zone`'s zone, W-403); a request's datetime is read as before. All times stored UTC via `TLocalDateTime.atUtc()`.
- Static utilities in `shared/util` are `T`-prefixed: `TCollectionUtil`, `TJsonMapper`, `TOptional`, `TLocalDate`/`TLocalDateTime`. Excel: `ExcelWorkbooks`, `ExcelSheet` and `ExcelColumn` (`shared/util/parser`) write workbooks; `ExcelParser` reads uploads. Dynamic queries: `QueryBuilder` builds a JPA `Specification` from `QueryFilter`s over the entity's own `SEARCHABLE_FIELDS`; OR is an `anyOf` group (W-663).
- 4-space indent, K&R braces, no star imports.
- Tests: `@ExtendWith(MockitoExtension.class)` with `@Mock`/`@InjectMocks`, `// Given` `// When` `// Then` sections (a review convention), methods named `methodName_whenCondition_expectedResult` (enforced by Checkstyle `methodNameTest` on `@Test` methods). Integration tests extend `AbstractIntegrationTest` (shared Testcontainers PostgreSQL, `generateToken(email, role)` helper; `cleanDatabase()` truncates every table but the seeded reference data and Flyway history, so a new table needs nothing there).

## Notes

- `api-collection/` is an OpenCollection-format HTTP request collection covering the API surface.