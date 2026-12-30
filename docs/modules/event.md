# `portfolio.event` — corporate actions: recorded, then applied per user and broker

> W-357b5 (D-906), written from the code at `review/taxplanning` on 2026-11-22. Every claim cites the line it was read from. Template:
> `docs/taxplanning-build/plans/W-357b.md` (tag `docs-history-m3`) C2a. This doc also holds the hand-worked figures `StockSplitIntegrationTest` and
> `CorporateActionGapAuditIntegrationTest` assert (§5), moved here from W-213's and W-264c's plans, which W-357b5 removed (W-357b C1a); both
> are still readable, e.g. `git show docs-history-m1:docs/taxplanning-build/plans/W-213.md`.

## 1. Purpose

A corporate action is what a company does to its shares: a bonus, a split, a demerger, a merger, a consolidation with cash, a scheme
merger, a segregated portfolio, a rights issue, a buyback, a dividend, or a change of name or symbol. An admin **records** an action
once, for everyone. Each user then **performs** a quarter's actions on their own lots, broker by
broker. A trade never waits for one (W-540d3c): a split, bonus, demerger or conversion due before a new trade is performed first, from the trade
path, through `DueCorporateActions` (an event `portfolio` publishes, `CorporateActionsDue`); a trade dated before one already
performed rebuilds its holding to take it, or is refused naming it (`portfolio`).

## 2. Boundaries

- A package of the `portfolio` module; it was the module `corporate` until W-677 (D-1652). Its tables are in the schema `portfolio` (W-694).
- `CorporateActionService` reads and writes lots and trades through `PortfolioService` and `TransactionService`.
- `TradeCorporateActions` checks the applied-action ledger before a trade.
  `CorporateActionType.FILTERABLE_CORPORATE_ACTIONS` lists the actions it considers.
- URL segment `corporate-actions` (`shared/web/ApiZones.java:26` – `:27`).

## 3. Routes

| Method and path | Zone | Body → answer | Where |
|---|---|---|---|
| `POST /api/v1/admin/corporate-actions` | admin | `CorporateActionDto` → text "Corporate action: … added successfully …"; an event already recorded, or an order number taken, is refused with `refusal` (`CorporateActionRefusal`: `reason`, `fields`, `isins`, `otherActionIds`, W-849); one entered wrongly gives `CorporateActionEntryRefusal`: `reason`, `field`, and `leg`, counted from 0 (W-879), as a correction and a promotion do | `controller/CorporateActionAdminController.java:27` – `:33`; `service/CorporateActionService.java:57` – `:79` |
| `POST /api/v1/admin/corporate-actions/entries`, `PUT …/entries/{id}` | admin | the same entry and correction, answering the `CorporateActionResponse` on file, with its `id` and `legs` (201 when added) (W-934) | `controller/CorporateActionAdminController.java`; `service/CorporateActionService.java` |
| `PATCH /api/v1/admin/corporate-actions/{id}` | admin | `CorporateActionPriority` (`priority`) → text; refused once the action is used, or while another of its stock and record date has the number (W-812); `refusal.reason` says which (W-849) | `CorporateActionAdminController.java:35` – `:41`; `CorporateActionService.java:89` – `:103` |
| `GET /api/v1/admin/corporate-actions/{id}/use` | admin | → `CorporateActionUseResponse`: `used`, and the ISINs it put on file, what a delete is refused for (W-811) | `CorporateActionAdminController.java`; `CorporateActionService.useOf` |
| `DELETE /api/v1/admin/corporate-actions/{id}` | admin | — refused with `refusal`: `ALREADY_USED`, `ISIN_PUT_ON_FILE` with the ISINs, or `NOT_ON_FILE` (W-849) | `CorporateActionAdminController.java:43` – `:47` |
| `PUT /api/v1/admin/corporate-actions/{id}/perform` | admin | — → text; applies a recorded `NAME_OR_SYMBOL_CHANGE` for every user (W-356a) | `CorporateActionAdminController.java:50`; `CorporateActionService.java:245` |
| `GET /api/v1/me/corporate-actions/{id}` | me | → `CorporateActionResponse` | `controller/CorporateActionController.java:24` – `:27` |
| `GET /api/v1/me/corporate-actions?ids=…` | me | → a page of `CorporateActionResponse`, latest record date first; narrowed by the optional `search` (every word in the code or name of the stock, or of the stock it became), `type`, and `from` with `to` on the record date, both ends kept (W-711) | `CorporateActionController.java`; `CorporateActionService.getCorporateActions`; `dto/CorporateActionFilter.java` |
| `GET /api/v1/me/corporate-actions/held?applied=&stockCode=&brokerName=&accountHolderId=&search=&from=&to=` | me | → a page of `HeldCorporateActionResponse` (`action`, `brokerName`, `holders` by id and name (W-758), `appliedAt`, absent while not applied, and `stillToCome`, true while the day it takes effect is after today): the splits, bonuses and demergers on shares the caller held when they fell due, one row per broker, latest record date first (W-710); `search` takes words of the stock's code or name, or of the stock it became, `from` and `to` its record dates, given together (W-888) | `controller/UserCorporateActionController.java`; `service/HeldCorporateActions.java` |
| `PUT /api/v1/me/corporate-actions/perform?allBrokers=` | me | `CorporateActionPerformDto` (`month`, `year`, `brokerName`) → `CorporateActionPerformResult`: each action considered, its `outcome` (`PERFORMED`, `ALREADY_PERFORMED`, or `SKIPPED` with its `reason` and a code for it, `skipReason` (W-836), such as a trade of that stock waiting for an answer, which stops no other action, W-734), and the keys it rebuilt with each key's `status` (W-540d3b); the action and each key give the `stockName` on file, and each key its `accountHolderName` (W-923) | `controller/UserCorporateActionController.java:21` – `:26`; `CorporateActionService.java:207` – `:225` |
| `PUT /api/v1/me/corporate-actions/{id}/perform?brokerName=` | me | — → the one action's entry of that answer; it applies the chosen action at one broker, skips one whose ex-date is ahead, and refuses a kind that is not applied to a holding (W-735) | `controller/UserCorporateActionController.java`; `CorporateActionService.performForBroker` |
| `POST /api/v1/admin/corporate-actions/staged/import` | admin | `multipart/form-data`: `exchange` (`NSE` or `BSE`), `file` (CSV), `heldOnly` (default `true`) → `StagedCorporateActionImportResult` counts `staged`, `skippedDuplicate`, `skippedNotHeld`, `skippedNonStructural` (W-540q2); a refused file gives `refusal.reason`, `EXCHANGE_NEEDED`, `EXCHANGE_NOT_KNOWN`, `NOT_THIS_EXCHANGES_FILE`, `NOTHING_IN_FILE` or `ROW_NOT_READ`, with the `row` and `column` (W-875) | `controller/StagedCorporateActionController.java:33` – `:40`; `service/StagedCorporateActionService.java:63` – `:94` |
| `GET /api/v1/admin/corporate-actions/staged?status=…&search=…&exchange=…&type=…&from=…&to=…` | admin | → a page of `StagedCorporateActionResponse` (`exchangeCode` as the exchange names the stock, and `stockCode`, the stock on file that is, null while none is registered to it, W-650e), optionally narrowed by `status` (`PENDING_REVIEW`, `PROMOTED`, `REJECTED`), by words of the code, company, ISIN or purpose, by exchange, by proposed type and by ex-date, `from` and `to` together (`dto/StagedCorporateActionFilter.java`, W-926), newest ex-date first then id (W-540q1) | `controller/StagedCorporateActionController.java:42` – `:47`; `service/StagedCorporateActionService.java:52` – `:61` |
| `POST /api/v1/admin/corporate-actions/staged/{id}/promote` | admin | reviewed `CorporateActionDto` → `StagedCorporateActionResponse` with status `PROMOTED` and `promotedActionId`; records the action, never performs it (W-540q1); refused while the row's stock is not on file, or for another stock than the row's (W-650e); `refusal.reason` is `NOT_ON_FILE`, `ALREADY_DECIDED`, `STOCK_NOT_ON_FILE` or `ANOTHER_STOCK` (W-870) | `StagedCorporateActionController.java:49` – `:53`; `StagedCorporateActionService.java:96` – `:110` |
| `POST /api/v1/admin/corporate-actions/staged/{id}/reject` | admin | `StagedCorporateActionRejectRequest` (`reviewNote`) → `StagedCorporateActionResponse` with status `REJECTED` (W-540q1); `refusal.reason` is `NOT_ON_FILE` or `ALREADY_DECIDED` (W-870) | `StagedCorporateActionController.java:55` – `:60`; `StagedCorporateActionService.java:112` – `:120` |

**An event refused while it is applied** (W-883) gives `refusal` (`CorporateActionApplyRefusal`): a `reason` and, unless the request itself is at fault,
the `event` (`id`, `type`, `stockCode`). A trade that needs the event applied first is refused with the same facts, and a waiting trade tried again
answers `CORPORATE_ACTION_NOT_APPLIED` in `failures`, where it answered `OTHER`; the sentence kept on the waiting trade is unchanged.

The admin routes also carry `@PreAuthorize` for `SUPER_USER`, on top of the zone's rule (`CorporateActionAdminController.java:27`, `:35`,
`:43`, `:49`; `StagedCorporateActionController.java:33`, `:42`, `:49`, `:55`).

**Refusals (400 unless said):**

| When | Message | Where |
|---|---|---|
| No `type` | "Field 'type' must not be null" | `dto/CorporateActionDto.java:21` – `:23` |
| No stock code; a code with an outer space (stock, to-stock, demerger stocks) | "Stock code is missing"; "Stock code \"…\" has a leading or trailing space …" | `CorporateActionService.java:588` – `:599`, `:577` – `:582` |
| No record date / ex-date | "Record date is invalid" / "Ex date is invalid" | `:603` – `:608` |
| A split ratio not two positive whole numbers | "A stock split's ratio is new shares to old shares, two whole numbers above nil such as 2:1, but it was …" | `:59` – `:61`; `dto/SplitRatio.java:22` – `:29` |
| A demerger: no detail; a ratio missing or not two positive whole numbers; no stock named; ratio, stocks and price ratio of different lengths; a price ratio missing, or not two per cents above nil (at most two decimals) adding up to 100 (W-381b) | "Demerger data is missing"; "A demerger's ratio is new shares to shares held …"; "A demerger names the stock it allots, but none was given"; "Demerger ratios must have one more element …"; "Demerger ratios and price ratios must have the same length"; "A demerger's price ratio is the per cent of cost each company keeps, main first, such as 86.49:13.51, adding up to 100, but it was …" | `:627` – `:671` |
| A bonus ratio missing or not two positive whole numbers (W-381b) | "A bonus ratio is new shares to shares held, two whole numbers above nil such as 1:1, but it was …" | `:673` – `:679` |
| A conversion (`MERGER`, `SCHEME_MERGER`, `CONSOLIDATION_WITH_CASH`, `SEGREGATED_PORTFOLIO`) with no legs, wrong or extra legs, a missing ratio, a cost share other than 100, a missing `CASH_PER_UNIT` leg, or segregated cost shares not summing to 100 (W-540i1) | "A MERGER requires its typed legs"; "A MERGER requires exactly one TO_INSTRUMENT leg"; "A MERGER TO_INSTRUMENT leg requires a whole ratio new:old such as 1:1"; "A MERGER TO_INSTRUMENT leg must carry costSharePercent 100"; "A CONSOLIDATION_WITH_CASH requires exactly one CASH_PER_UNIT leg beside its TO_INSTRUMENT leg"; "SEGREGATED_PORTFOLIO TO_INSTRUMENT costSharePercent values must sum to 100, got …" | `CorporateActionLegShapes.validateExplicitLegs` |
| The same type already recorded for that stock and record date | "Corporate actions is already present id: …" | `:64` – `:70` |
| Another action that stock and date already has this priority | "Update the priorities for the corporate actions with Ids: …" | `:72` – `:75` |
| Perform: no broker and not `allBrokers` | "Invalid action perform details: …" | `:131` – `:133` |
| Perform: a month that does not start a quarter | "A quarter starts in one of [JANUARY, APRIL, JULY, OCTOBER], but the month was '…'" | `:171` – `:178` |
| Perform: a bonus with no allotment date | "The bonus on … has no allotment date; a bonus share's holding period runs from its allotment (…)" | `:273` – `:278` |
| A rename with no new code or no new name, at entry or at perform | "A name or symbol change names the stock's new code, but none was given" (or "… new name …") | `:663` |
| Admin perform: no action has the id | "No corporate action found with id: …" | `getCorporateActionDetails` |
| A demerger allotting a stock not on file with only one of its ISIN and `instrumentKind`, or no name; one on file as another kind (W-783) | "Demerged stock … is not on file, so it needs its stockName, isin and instrumentKind, such as COMPANY_SHARE"; "Demerged stock … is on file as COMPANY_SHARE, not REIT" | `service/DemergedStocks.java` |
| Perform of a demerger that gives a stock not on file, or one of another type (W-650g) | "GHOSTCO is not on file; confirm the instrument at …"; no lot has moved | `CorporateActionService.java` (`requireStocksOf`) |
| Admin perform of a bonus, split or demerger; of anything else | "A STOCK_SPLIT applies per user and broker, through PUT /api/v1/me/corporate-actions/perform"; "A RIGHTS_ISSUANCE is recorded, not performed" | `:245` |
| Admin perform of a rename whose old and new code both hold fund shares for one tax year, bond facts, or a charge profile starting on one day | "BARBEQUE cannot become UFBL: both have fund shares for [2025-26], and one would be lost; remove one before renaming" (and alike) | `portfolio/instrument/service/StockRenameService.java`, `brokercharges/service/ChargeStockRenameService.java` |
| A caller without `SUPER_USER` on an admin route | 403 | the zone; `CorporateActionGapAuditIntegrationTest` |
| Promote or reject a staged row that is not pending | "Staged corporate action … is PROMOTED, not PENDING_REVIEW" (or `REJECTED`) | `StagedCorporateActionService.java:164` – `:172` |
| Promote or reject a staged id that does not exist | "No staged corporate action found with id: …" | `StagedCorporateActionService.java:165` – `:166` |
| Import with a missing or unknown `exchange` | "Exchange is missing; it is one of [BSE, NSE]"; "Exchange \"…\" is not one of [BSE, NSE]" | `StagedCorporateActionService.java:65` – `:71` |
| Import an exchange CSV with a missing required header, wrong field count, malformed date or malformed ISIN | "The NSE corporate-action CSV is missing required column(s): …"; "Row 2, EX-DATE: \"…\" — not a date (…)"; "Row 2, ISIN: \"…\" — an ISIN is 12 characters …"; a non-UTF-8 file is refused alike | `service/parser/CorporateActionCsvReader.java:112` – `:130`, `:154` – `:158`, `:209` – `:221`, `:245` – `:254` |

## 4. Stored data

PostgreSQL tables (W-337d1, D-945; Flyway `db/migration/corporate/V2__corporate.sql` and `V7__corporate_action.sql`). Primary keys are caller-assigned `VARCHAR(255)` with `@PrePersist` UUID default.

**`corporate_action`** + child table **`corporate_action_demerger_stocks`** (`entity/CorporateActionEntity.java:29` – `:98`), one row per recorded action:
- **Plain columns:** `stock_code`, `stock_name`, `to_stock_code`, `to_stock_name`, `description`, `action_price`, `ratio` (`TEXT`).
- **`type` and `asset_type`:** `@Enumerated(EnumType.STRING)` (`:52` – `:58`).
- **Dates:** `record_date`, `ex_date`, `allotment_date` (`DATE`, `:63` – `:72`).
- **`priority`** (`INT`, `:74` – `:75`).
- **`demerger_detail`** (`entity/model/DemergerDetail.java:14` – `:45`): `demerger_ratio`, `demerger_price_ratio`, `main_stock_code`, `main_stock_name` embedded on `corporate_action`, and `demerger_stocks` (`stock_code`, `stock_name`) as an eager `@ElementCollection` in `corporate_action_demerger_stocks` (`corporate_action_id` FK).
- **`created_by`, `updated_by`, `created_at`, `updated_at`** (`AuditColumns`, `:87` – `:89`).
- **Indexes:** `corporate_action_stock_record_idx (stock_code, record_date)`, `corporate_action_type_record_idx (type, record_date)`, `corporate_action_demerger_stocks_ca_idx (corporate_action_id)`.

Every email in it is an actor's, inside `AuditColumns`.

**`applied_corporate_actions`** (`entity/AppliedCorporateActionEntity.java`) records each action by id, user, broker and holder, with the stock code and time applied. A row without a holder can come from V49's backfill or an action performed without lots.

A performed action is also copied into each lot's `corporate_actions` and each touched transaction's (`portfolio`).

**`staged_corporate_actions`** (`entity/StagedCorporateActionEntity.java:29` – `:87`; Flyway `db/migration/corporate/V59__staged_corporate_actions.sql:2` – `:23`) holds exchange corporate-action rows waiting for or decided by review (W-540q1):
- **Plain columns:** `source_exchange`, `exchange_code` (as the exchange names the stock, never the app's code), `isin` (only what the row states), `company_name`, `raw_purpose`, `ex_date`, `record_date`, `proposed_type` (nullable, `@Enumerated(EnumType.STRING)`), `proposed_payload_json`, `promoted_action_id`, `review_note`.
- **`status`:** `PENDING_REVIEW`, `PROMOTED` or `REJECTED`, `@Enumerated(EnumType.STRING)` (`:68` – `:70`).
- **`created_by`, `updated_by`, `created_at`, `updated_at`** (`AuditColumns`, `:78` – `:80`).
- **Unique index:** `staged_corporate_actions_source_key_idx (source_exchange, exchange_code, ex_date, raw_purpose) NULLS NOT DISTINCT` (V59; V77 renamed `stock_code` to `exchange_code`, W-650e), so an overlapping upload cannot stage the same source row again — including when `ex_date` is absent or the earlier row was rejected. A row leaves `PENDING_REVIEW` once; its id is a caller-assigned `VARCHAR(255)` with a `@PrePersist` UUID default (`:82` – `:87`).

## 5. Behaviour

**Staged review queue** (W-540q1, W-540q2): `StagedCorporateActionService.staged` pages rows optionally filtered by status, newest
ex-date first then id (`StagedCorporateActionService.java:52` – `:61`). Import selects the parser by `exchange` (`NSE` or `BSE`; `:65` – `:71`)
and stages each returned row that passes the held-only filter and the unique source-key check (`:73` – `:94`). Parsers match headers
case-insensitively ignoring spacing, hyphens and underscores, require `SYMBOL`/`Security Code`, `PURPOSE` and `EX-DATE`/`Ex Date`, and
read dates as `yyyy-MM-dd`, `dd-MM-yyyy`, `dd/MM/yyyy` or `dd-MMM-yyyy` (`service/parser/CorporateActionCsvReader.java:112` – `:130`,
`:209` – `:221`). A row whose purpose names exactly one structural action (`BONUS`, `STOCK_SPLIT`, `BUYBACK`, `DEMERGER`, `RIGHTS_ISSUANCE`)
is proposed with `proposed_type` and a payload `{"type":"…"}` plus `"ratio":"new:old"` only when the purpose states one explicit ratio;
a pure `DIVIDEND` / `AGM` / `EGM` / `INTEREST` purpose is skipped and counted, and an unknown or conflicting purpose stages with
`proposed_type = null` for review — ratios are never guessed (`:161` – `:198`, `:200` – `:207`). The held filter uses
`HeldInstrumentsLookup.held` over every user's lots, trades and movements (`HeldInstrumentsLookup.java:23` – `:46`); a row's stock
is the one its ISIN, else its exchange's symbol or number, is registered to (W-650e), worked out again whenever the row is shown. A row
not on file whose name is a held code is staged as unknown for the reviewer rather than dropped.
`heldOnly=false` stages all structural rows. Promote requires a `PENDING_REVIEW` row (`:97`, `:164` – `:172`), calls
`CorporateActionService.addCorporateAction(reviewedAction)` (`:99`) so all the action rules above apply, reads back the action just
recorded by stock code, record date and type (`:100` – `:104`), then sets `PROMOTED` and `promoted_action_id` (`:105` – `:109`). It never
performs the action: `PUT /api/v1/admin/corporate-actions/{id}/perform` stays a separate step. Reject requires a `PENDING_REVIEW` row,
sets `REJECTED` and stores the reviewer's `review_note` (`:113` – `:120`); the unique source key keeps the rejected row from being
staged again. A refused recording throws inside the transaction and leaves the staged row `PENDING_REVIEW`.

**Which actions apply.**
- `BONUS`, `STOCK_SPLIT`, `DEMERGER`, `MERGER`, `CONSOLIDATION_WITH_CASH`, `SCHEME_MERGER`, `SEGREGATED_PORTFOLIO`,
  `RIGHTS_ENTITLEMENT`, `RIGHTS_ENTITLEMENT_LAPSE`, `PARTLY_PAID_CALL` and `BOND_FACE_VALUE_REDUCTION` hold trades and are
  performed (`dto/enums/CorporateActionType.java`, `FILTERABLE_CORPORATE_ACTIONS`; `CorporateActionService.performPendingCorporateAction`).
- `RIGHTS_ISSUANCE`, `BUYBACK` and `DIVIDEND` are only recorded (W-316). A new `BUYBACK` requires `windowOpens`,
  `windowSettles` and a positive offer price in `actionPrice` or a `CASH_PER_UNIT` leg. Its `exDate` is optional
  (`CorporateActionLegShapes.java:55`, `CorporateActionService.java:883`).
- `NAME_OR_SYMBOL_CHANGE` (W-356a, D-1174) is recorded like any action, then applied once for every user by the admin perform
  (`:256`): a symbol is the same for every holder. Every row keyed on the old code moves to the new code and name **whatever its
  date** — lots and transactions (each gets the rename's copy), pending
  trades, trade outcomes, user charges, instrument aliases, fund shares, bond facts, charge profiles (`StockRenameService.java:47`,
  `ChargeStockRenameService`), earlier actions naming the code (as the stock, a demerger's main stock or a stock it allots) and their
  applied-action rows (`StockCodeReferences.java:95` – `:97`). The
  rename's own row keeps the old code as the fact. A second run finds nothing under the old code and changes nothing. From the moment
  a rename is recorded, a trade under the old code is refused whatever its date, naming the latest code (W-356b; `portfolio.md`
  refusals), so record and apply together.

**A user's perform** (`:129` – `:223`):
1. **The quarter** is that `month` (JANUARY, APRIL, JULY or OCTOBER) of `year`, to the day before the next quarter starts (`:147` – `:157`).
2. **The actions:** those performable types with a record date inside it, oldest record date first, then priority (W-314;
   `repository/CorporateActionRepository.java:26` – `:28`).
3. **Skipped** actions include those whose ex-date is ahead (W-739). An action already applied for the user and broker
   with no remaining holdings to process answers `ALREADY_PERFORMED` (`CorporateActionService.java:359` – `:371`).
4. **Applied** actions get a ledger row per holder (`CorporateActionService.java:717`, `:877` – `:890`).
5. **No lots** still results in a ledger row with no holder (`CorporateActionService.java:371`).

**A bonus** (`:269` – `:413`), per **account holder** at the broker (W-312, `:297` – `:317`):
- **Count:** the holder's whole shares × new ÷ old, rounded down to whole shares (`:323` – `:327`).
- **One new lot:** at price 0, dated the **allotment date**, with no charges, sales or actions of its own (`:336` – `:345`, `:363` – `:370`).
- **One new transaction:** copied from the holder's first buy, with price, value, charges and identifiers cleared (`:383` – `:402`). More than
  one new transaction refuses (`:330` – `:333`).

**A split** (`:453` – `:491`):
- Each lot becomes quantity × new ÷ old at price × old ÷ new (`dto/SplitRatio.java:31` – `:39`). Cost, date and charges are unchanged, and
  transactions are left as the record of what was traded (W-213, D-438).
- The ratio is parsed before anything changes, so a malformed stored one refuses and writes no applied-action row (`:455`).

**A demerger** (`:493` – `:574`):
- **The ratio** is read **new:held** (W-313; `:506` – `:509`, `dto/context/DemergedStockContext.java:3` – `:6`).
- **The price ratio** is read as two **percentages**, main first (`:511` – `:513`).
- **Exactly one** demerged stock is allowed (`:515` – `:517`).
- **The held lot** keeps its quantity and date, its price × main% ÷ 100, and is renamed to the main stock (`:544` – `:549`).
- **A new lot** of the demerged stock: quantity × new ÷ held, price × other% ÷ 100 × held ÷ new, the same date and holder (`:554` – `:574`).
  A share made up of several lots' parts carries each part's cost; only a last part that completes no share is left out (W-540q4).
  Its cost evidence is the weakest of the parts, so a part of unknown cost makes the share's cost unknown (W-540q5).

**A conversion** (W-540i1, W-573; `MERGER`, `CONSOLIDATION_WITH_CASH`, `SCHEME_MERGER`, `SEGREGATED_PORTFOLIO`; `CorporateActionLegShapes`,
`CorporateActionEffects.convert`): its target instruments, ratio and cost shares are its **typed legs** (`TO_INSTRUMENT`, `CASH_PER_UNIT`),
so a conversion requires explicit `legs` and no DB migration. The entitled source lots are closed and target lots are opened, each
carrying the source's acquisition date and cost per unit, and named by the source lot's first buy transaction so a rebuild keeps the
link. Charges are what remains after earlier sales (paid less already allocated), with the remaining per-code breakdown, moved by
`LotChargeAllocator.carryRemainingShare` the same way on the live path and in the replay. `MERGER`, `SCHEME_MERGER` and
`CONSOLIDATION_WITH_CASH` carry one `TO_INSTRUMENT` leg (`ratio` new:old, `costSharePercent` 100): the quantity scales by the ratio;
a whole-unit conversion (`MERGER`, `CONSOLIDATION_WITH_CASH`, a converting `PARTLY_PAID_CALL`) rounds on the running total across the
holder's lots and gives a share made up of several lots' parts each part's cost and the weakest part's cost evidence, as a demerger
does (one calculation, `WholeShareAllotment`, W-540q5), while a scheme merger keeps fractional units. `CONSOLIDATION_WITH_CASH` also
carries one `CASH_PER_UNIT` leg, the cash paid per unit recorded as a fact (its tax treatment is blocked, W-540 §A9). `SEGREGATED_PORTFOLIO`
carries two `TO_INSTRUMENT` legs whose `costSharePercent` values sum to 100: each leg keeps its ratio's units, and splits the price
and remaining charges by its cost share (100 units at ₹10 become 100 at ₹9 and 100 at ₹1). A leg's `targetIsin`, when stated, is
written on the credit and the lot; perform refuses the action when the registry holds a different ISIN for that target on the
ex-date, naming both. Applying a conversion to a holding with a removed-flow trade is refused.
`MERGER` and `SCHEME_MERGER` convert one instrument into another; `CONSOLIDATION_WITH_CASH` may keep the same code or name a new ISIN
through its leg's `targetIsin`.

**Rights, calls and bond reductions** (W-540i2): a rights credit has one `TO_INSTRUMENT` leg with a whole ratio and zero cost;
the parent lots remain open. A separate `RIGHTS_ENTITLEMENT_LAPSE` action closes open entitlement lots, with its `LAPSE` date
equal to its ex-date. A `PARTLY_PAID_CALL` carries a `CALL` leg due on its ex-date, increasing unit cost; an optional 1:1
target leg converts on that date. `BOND_FACE_VALUE_REDUCTION` records a `FACE_VALUE_TO` leg and optional `CASH_PER_UNIT`
leg without closing the bond lot. The applied action ledger records these facts; their tax treatment is separate.


### Worked examples (by hand; the tests assert these)

**Splits** (`StockSplitIntegrationTest`; W-213's table):

| Lot before | Ratio | Lot after | Cost before = after |
|---|---|---|---|
| ZERODHA 100 @ 1,000, charges 20 | 2:1 | 200 @ 500, charges 20 | 1,00,000 |
| ZERODHA 30 @ 900 | 2:1 | 60 @ 450 | 27,000 |
| UPSTOX 40 @ 800, performing for ZERODHA | 2:1 | unchanged | 32,000 |
| ZERODHA bought on or after the record date | 2:1 | unchanged | — |
| ZERODHA 100 @ 1,000 | 3:2 | 150 @ 666.67 | 1,00,000 |
| ZERODHA 100 @ 1,000 | 1:2 | 50 @ 2,000 | 1,00,000 |

After the 2:1 split, a V2 sale of 50 at 700 from the first lot costs 50 × 500 = ₹25,000, with the buy date unchanged.

**The gap-audit scenarios** (`CorporateActionGapAuditIntegrationTest`; Zerodha equity delivery bought through V2 at ₹0 charges; W-264c's
table):

| Scenario | Expected |
|---|---|
| Bonus 1:2 on 3 shares | +1 (3 × 1 ÷ 2 = 1.5, whole shares only) |
| Split 2:1 on 10 @ ₹500 | 20 @ ₹250; cost ₹5,000 |
| 5 bought the day before the record date, 7 on it; bonus 1:1; a buy of 3 after it | the bonus applied first, on the 5 only: 5 + 7 + 5 + 3 = 20; a later perform changes nothing |
| Demerger 1:1, price 80:20, on 10 A @ ₹1,000 | A 10 @ ₹800, B 10 @ ₹200; ₹10,000 in all |
| Sell 5 B at ₹300 through V2 | recorded; gain 5 × (300 − 200) = ₹500 |
| Perform the same quarter twice | the second changes nothing |
| Split 2:1 (record 10 Jan) and bonus 1:1 (record 20 Jan), one quarter, on 10 @ ₹100 | 20 @ ₹50, then +20 @ ₹0 = 40, cost ₹1,000 |
| A month not starting a quarter | 400 naming the four months |
| Admin routes without `SUPER_USER` | 403 |
| Self 10 and Mother 6 at one broker; bonus 1:1 | Self 10 + 10, Mother 6 + 6 |
| Self 3 and Mother 3; bonus 1:2 | 1 each (pooled would give 3) |
| ITC's demerger: 1,000 ITC @ ₹400, 1:10 (new:held), price 86.49:13.51 | ITC 1,000 @ ₹345.96 (₹3,45,960); ITC Hotels 100 @ ₹540.40 (₹54,040); ₹4,00,000 kept |
| A demerger ratio not two whole numbers | 400 naming the form |
| A rights issue (15 Jan) and a bonus (20 Jan) in one quarter; a buy after the rights issue | the buy is recorded at once; the quarter's bonus applies |

## 6. Configuration

None of its own. A multi-document perform is all-or-nothing only on a replica set with `app.mongodb.transactions-enabled`
(`CorporateActionService.java:124` – `:129`).

## 7. Tests

| Class | Cases |
|---|---|
| `CorporateActionIntegrationTest` | 48 |
| `CorporateActionGapAuditIntegrationTest` | 15 (above) |
| `StockSplitIntegrationTest` | 7 (above) |
| `SplitRatioTest` | 4 |
| `CorporateActionLegShapesTest` | the legacy-to-leg derivation, window/tender refusals, and each conversion's leg shape (W-540i1) |
| `CorporateActionEffectsTest`, `HoldingReplayTest` | the split/bonus/demerger arithmetic, and each conversion's replay (W-540i1) |
| `BonusAllotmentIntegrationTest` | 3 |
| `EarlierQuarterHoldIntegrationTest` | 2 |
| `StockRenameIntegrationTest` | 13 (W-356a, W-356b) |
| `StagedCorporateActionServiceTest` | 13 — import counts/held filter/alias resolution, promote/reject transitions, missing staged id, refused body, paged order (W-540q1, W-540q2) |
| `StagedCorporateActionIntegrationTest` | 6 — list by status/all, promote without perform, refused promote, reject, unique source key, admin-only (W-540q1) |
| `StagedCorporateActionImportIntegrationTest` | 7 — NSE held-only and re-upload dedup, `heldOnly=false`, BSE scrip alias, ISIN match, unknown exchange/header 400, admin-only (W-540q2) |
| `NseCorporateActionCsvParserTest` | 6 — structural/noise classification, header/date drift, missing columns, ratio never guessed, ISIN column (W-540q2) |
| `BseCorporateActionCsvParserTest` | 4 — BSE headers, structural/noise classification, missing column, empty file (W-540q2) |
| others | `portfolio`'s and `tax.planning`'s tests read corporate actions on lots |

## 8. Known gaps (placed as W-381, D-906)

1. *Fixed by W-381a (D-1078).* The guard row stored the **ex-date** but the skip, the trade block and the replay read it against the
   **record date**, so an action whose ex-date was before its record date (the norm before T+1 settlement) was applied again on every
   perform — a 2:1 split performed twice left 400 shares, not 200. The ledger now identifies each action by id. Runbook §1.6 counts the stored
   actions that could have been reached.
2. *Fixed by W-381b (D-1080).* A bonus ratio was checked only for one `:`, so `a:b` was stored and failed at perform in Java's words, and a
   missing one was a `NullPointerException`. It is now refused at entry unless it is two whole numbers above nil.
3. *Fixed by W-381b (D-1080).* A demerger's price ratio, read as per cents of cost, was checked only for its length (`4:1` would have priced the
   main lot at 400 %), and a missing ratio, price ratio or stock list was a `NullPointerException`. Each is now refused at entry in words.
   Rows stored before are not re-checked at perform; runbook §1.8 counts them.
4. *Fixed by W-356a (D-1174).* The admin name change acted on every user at once and was not stored, and a lot under the old code after the
   record date stayed under it. A rename is now a recorded row, applied by id, moving every row of the old code whatever its date (§5).
   A trade entered under the old code once the rename is recorded is refused, naming the new code (W-356b, D-1175).
5. *Fixed by W-381b (D-1080).* The empty-holdings path of a bonus now returns, as the split's and demerger's do.
6. *Fixed by W-381c (D-1113).* The run log printed every action of the quarter as a whole entity, audit metadata included; it now
   prints the count, the broker, the quarter's dates and the action ids (`CorporateActionService.java:176`).

## 9. Not covered here

- The lots: `portfolio`.
- A bonus's holding period in tax: `tax.engine` (D-307).
