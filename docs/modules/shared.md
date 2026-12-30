# Module `shared` — what every module stands on

> W-357b8 (D-914), written from the code at `review/taxplanning` on 2026-11-22. Every claim cites the line it was read from; a bare
> path is under `src/main/java/com/thiru/wealthlens/shared/`. Template: `docs/taxplanning-build/plans/W-357b.md` (tag `docs-history-m3`) C2a.

## 1. Purpose

`shared` is what every module stands on, and holds no business of its own:
- the route zones and `@CallerEmail` (`web/`);
- the one error shape (`exception/`);
- audit metadata, the JSON column converter and the dynamic query filter (`entity/`);
- transaction and Mongo configuration (`config/`);
- the `T`-prefixed utilities (`util/`).

## 2. Boundaries

- `OPEN` module, `allowedDependencies = {}` (`package-info.java`): a library that uses no module (W-691, D-1656).
- **Every module depends on it.**
- URL segments `settings` for `shared.settings` and `overview` for `shared.overview` (`web/ApiZones.java`, `MODULE_PATHS`).

## 3. Routes

| Method and path | Zone | Body → answer | Where |
|---|---|---|---|
| `GET /api/v1/public/settings/time-zone` | public | → `TimeZoneResponse` (`{"zone": "Asia/Kolkata"}`, `app.time.zone`; W-403) | `settings/controller/TimeZoneController.java:18` – `:21` |
| `GET /api/v1/admin/overview` | admin | → `AdminOverview`: `waiting`, seven names with their counts; each module counts its own by `WaitingForAdmin` (W-808) | `overview/controller/AdminOverviewController.java` |

## 4. Behaviour

**Routes and the caller** (`web/`):
- **Prefixes:** `ApiZones` gives every controller `/api/v1/{public|me|admin}/{module}`, from its annotation and its package
  (`ApiZones.java:19` – `:62`); a two-segment key names a sub-package whose word is not its module's — `shared.settings` → `settings`
  (W-403).
- **Times on the wire:** every `LocalDateTime` and `Instant` a route answers is UTC with `Z`, to the second, written by
  `config/WireTimeFormat.java:24` – `:51` on Spring's HTTP mapper only; stored JSON is unchanged (W-403, D-958).
- **The caller:** `@CallerEmail` resolves to the token's name and refuses a request without one (`CallerEmailResolver.java:14` – `:29`).
- **The request id:** `RequestIdFilter` runs first of all filters. It gives each request a fresh UUID, which the answer returns as
  `X-Request-Id` and every log line prints (`RequestIdFilter.java:23` – `:48`).
- **The API spec:** `ApiDocs` keeps `@CallerEmail` out of it and shows a page as `page` and `size` (`ApiDocs.java:13` – `:24`).

**Errors** (`exception/ControllerAdviser.java:36` – `:243`): every error is an RFC 9457 `ProblemDetail`.
- **400:** `IllegalArgumentException` (and `BadRequestException`) thrown by the app's own code, with its message; one the JDK or a
  library threw, "The request could not be accepted. Quote X-Request-Id … when you report it." (logged at ERROR); an unreadable body (named field and what it accepts); a missing
  parameter or part; a wrong type; an upload too large; a constraint (each field named).
- **401** our message (a refresh token), or Spring's sign-in refusal as "The email or password is not correct"; **403** our message,
  or Spring's as "This account may not do this"; **404** "No route answers this path"; **405** "This route does not accept DELETE; it
  accepts GET"; **415** "This route does not read application/pdf; send application/json" (the route's concrete types).
- **406** "This route does not answer in the format asked for; it answers in application/json" (the route's concrete types, W-907).
- **429** `TooManyAttemptsException`, with `Retry-After`; **503** `ServiceUnavailableException`; **409** `TradeCollisionException`.
- **500** anything else, answered "Something went wrong. Quote X-Request-Id … when you report it" and logged with its stack trace.
- A refusal is logged at WARN: by its kind and code alone where it has one, such as `TradeRefusal NOT_ENOUGH_SHARES`, since its sentence can
  quote a person's own figures (`RefusalFacts`, W-896); else by its message. Where the framework's own message quotes what was sent (a refused field, an unreadable
  body, a parameter of the wrong type), the log has our sentence without the value, which may be a password; the answer still names it (W-891).
  A sentence of the app's own without a code is logged as it is.
- A trade, gift, move between brokers, correction or property sale is logged by its kind and id, never its stock, quantity, price or day (W-895).
  One warning keeps the stock: a scheme whose charge profile is missing (`ChargeEngine`), since that is what has to be added.
- A failed database write is logged with its SQL state and the rule it broke, never the row: `logServerErrorDetail: false` on the data source
  (`application.yaml`, W-890).
- A request refused before the route runs gives `refusal` (`RequestRefusal`, W-908): the `reason`, `FIELDS_NOT_VALID`, `BODY_MISSING` or
  `BODY_NOT_READABLE`, and in `fields` each field or parameter to correct as a `FieldFault`: its name, its own `reason`, what it `needs` in
  words, and the values `accepted` where it takes only some. It never holds what was sent. A list's filter of the wrong type is told the same way (W-905).
- Text holding a zero character, which PostgreSQL cannot store, is a 400 naming the field (`web/ZeroCharacterGuard`, W-906). It reads every JSON body
  and parameter; an uploaded file is not read there.
- A `page` past the last one the database can count to, 10737418 at 200 rows a page, is a 400 (`web/PageNumberGuard`, W-907).
- A name a person types for a person, taxpayer, family member, employer, landlord, lender or draft is at most 200 characters (`dto/NameLength`, W-909).
- A number in a JSON body that is none, "NaN", "Infinity" or a figure past the largest double, is a 400 naming the field (`config/FiniteNumbers`, W-951). A tax
  draft's amounts are `Money`, a decimal that can hold none of these, so its patch needs no such check (W-955).
- An entry's quantities, prices and amounts are at most 1,000,000,000,000 (`dto/AmountLimit`), its dates 1900-01-01 or later (`dto/EntryDate`, code
  `TOO_EARLY`), its notes and reasons at most 1,000 characters (`dto/NoteLength`) (W-952, W-954).
  W-955 put the same limits on what was left: a taxpayer's and a family member's days, an import's start, a demat account's opening, a chit's days,
  share evidence, prices given for the yearly return, a charge simulation, addresses, a bank's name, a stock's name on a movement or a transfer
  and a trade's `idempotencyKey` (200). A grievance or its answer is at most 10,000 characters. The calculators keep their own limit of 11 digits.
- A list that cannot be narrowed as asked gives `refusal` (`FilterRefusal`, W-910): a `reason`, the `field` as the caller names it, and `accepted`, the
  values a field takes where it takes only some. It covers `from` and `to` (`DatePeriod`) and `queryFilters` (`QueryBuilder`).

**Field protection:** none since W-428c (D-1039) — personal data is stored plain (D-1036); the logs still mask every email and PAN
(`logback-spring.xml`, `EmailLogMaskTest`, `PanLogMaskTest`). Encryption again, with key rotation, was W-429, removed as not needed (D-1194).

**Dynamic queries** (`entity/query/`, W-663): `QueryBuilder.build(user, fields, filters)` turns a caller's `QueryFilter`s into one JPA `Specification`.
- **The caller's own email is forced,** joined by "and" outside every group; a filter naming an email is dropped, and one inside a group refused.
- **Only the searched entity's `SEARCHABLE_FIELDS`** may be filtered (`AssetEntity`, `TransactionEntity`, `UserChargeEntity`); each
  `SearchableField` states its type, which says how a value is read. `isDateField` is accepted and not read.
- **Filters are joined by "and"; `anyOf` is a group of which one must hold,** one level deep. A flat `logicalOperation: OR` is a 400.
- **Each `FilterOperation` holds its own rule.** `CONTAINS` is one of a list (`values`); `CONTAINS_TEXT` is part of a word, whatever its case.

**Expressions stored as data** run only in a read-only SpEL context; a type, constructor or bean reference is refused when written
(`util/expression/SafeExpressions.java:37` – `:72`).

**Transactions:** `@Transactional` runs on the JPA transaction manager Spring Boot configures for the PostgreSQL data source
(`spring-boot-starter-data-jpa`, `pom.xml:23`); no class of the app configures one, and there is no switch. The Mongo
transaction switch and `TransactionSafetyAuditor` went with the port to PostgreSQL (W-337e).

**Utilities** (`util/`):
- `TMoney`: paise canonicalisation, decision TL-8 (`docs/modules/portfolio.md` §10).
- `FinancialYear`: `2025-2026` labels and parsing.
- `DoubleUtil`'s tolerance.
- The Excel writers and parser.
- `TJsonMapper`, `TCollectionUtil` and `TOptional`.

## 5. Tests

| Class | Cases |
|---|---|
| `ControllerAdviserTest` | 28 |
| `RouteAccessIntegrationTest`, `FinancialYearTest` | 8 each |
| others | `CallerMistakeIntegrationTest` (the error shapes), `EmailLogMaskTest`, `PanLogMaskTest`, `RequestIdIntegrationTest` |

Counts are `@Test` / `@ParameterizedTest` annotations per file (grep), not executions.

## 6. Known gaps (placed as W-388, D-914)

1. **Fixed by W-388a (D-1092): a query filter that omitted `isDateField` answered 500.** `QueryFilter.isDateField` is `@NotNull`
   and `BulkGetRequest`'s filters `@Valid`, so the search routes answer 400 "Field 'queryFilters[0].isDateField' must say whether
   the filter's value is a date: true or false". Since W-663 the
   field's own type says so, and `isDateField` may be left out.
2. **Fixed by W-388a (D-1092): `STARTS_WITH` let the caller's text act as a pattern.** Since the PostgreSQL move it was SQL `LIKE`
   with the text unescaped, so `%` and `_` were wildcards (`"%CS"` found TCS); `QueryBuilder` now escapes `\`, `%` and `_`
   and matches a literal prefix.
3. **Fixed by W-388b (D-1099): framework and JDK text reached the caller.** An `IllegalArgumentException` passes its message
   only when the application's own code threw it (its top stack frame is a `com.thiru.wealthlens` class). One the JDK or a library threw
   ("No enum constant …", "For input string") answers 400 "The request could not be accepted. Quote X-Request-Id … when you report it."
   and is logged at ERROR with its trace. 405, 415 and 404 are told from the request and the route, and Spring's own 401/403 in the app's
   words. A body refusal with no field error names the whole-body errors, or answers "The request body is not valid", not a 500.
4. *Closed by W-388d (D-1109).* `TransactionSafetyAuditor` caught `Exception`, an index out of bounds used as control flow. The class
   is gone with the PostgreSQL port (W-337e), with the Mongo transaction switch it reported on.

## 7. Not covered here

- The privacy duties: `docs/modules/privacy.md`. Sign-in and tokens: `docs/modules/auth.md`.
