# `portfolio.charges` — what a trade, an account or a redemption costs, priced from rate cards

> W-357b6a (D-908), written from the code at `review/taxplanning` on 2026-11-22. Every claim cites the line it was read from; a bare
> path is under `src/main/java/com/thiru/wealthlens/portfolio/charges/`. Template: `docs/taxplanning-build/plans/W-357b.md` (tag `docs-history-m3`) C2a.
> This doc also holds the hand-worked figures `ChargeGapAuditIntegrationTest` asserts (§5), moved here from W-264b's review
> (`reviews/2026-11-13-charge-engine-gap-audit.md` §2, deleted by W-357b6b and readable at tag `docs-history-m1`). The design notes it replaces, `docs/charges-engine/`, were deleted by W-357b6b
> (D-909) and are still readable at tag `docs-history-m1`, e.g. `git show docs-history-m1:docs/charges-engine/decisions.md`. The code
> cites that design by name (ADR-n, AC-n, FR-8, OD-8, CE-5, D1 – D10, the PRD, the tech spec); §10 says what each name it cites means.

## 1. Purpose

A broker, the exchange, the regulator, the state and a fund each take a cut of a trade. This module prices those cuts from **rate cards**,
which are data, not code: a card is a list of rules, and adding or repricing a charge is a new or edited rule, not a Java change
(`entity/ChargeRule.java:21` – `:28`). It records what each trade cost, line by line, so a contract note can be rebuilt from one document
(`entity/UserChargeEntity.java:31` – `:42`), and `portfolio` uses that figure as the cost basis on a V2 buy.

## 2. Boundaries

- A package of the `portfolio` module; it was the module `brokercharges` until W-677 (D-1652). Its tables are in the schema
  `portfolio` (W-694). Its `engine` uses only the portfolio's enums and instrument lookups, which `ArchitectureTest` checks.
- **The rest of `portfolio` depends on it** (11 classes, grep): `ChargeRecordingGateway` is declared in `portfolio`
  (`portfolio/trade/service/ChargeRecordingGateway.java:8`) and implemented here (`service/ChargeRecordingGatewayImpl.java:49`).
  `PortfolioService` prices each buy and sale through it (`portfolio/trade/service/PortfolioService.java:433`, `:533`); `ProfitAndLossService`
  folds the computation into the P&L charge summary (`portfolio/profitloss/service/ProfitAndLossService.java:322` – `:329`); erasure deletes `user_charges` and `charge_accounts`
  (`portfolio/trade/service/UserRecordsErasureService.java:73` – `:74`).
- **It reads `portfolio`'s** `TransactionRepository` for the reconciliation (`service/ChargeReconciliationService.java:48`), and
  `portfolio.event`'s `CorporateActionType` on a simulated trade (`dto/request/ChargeSimulationRequest.java:63`).
- URL segment `charges` (`shared/web/ApiZones.java:26`).

## 3. Routes

| Method and path | Zone | Body → answer | Where |
|---|---|---|---|
| `POST /api/v1/me/charges/simulate` | me | `ChargeSimulationRequest` → `ChargeBreakdownResponse`; writes nothing | `controller/ChargeSimulationController.java:37` – `:40`; `service/ChargeSimulationService.java:60` – `:75` |
| `POST /api/v1/me/charges/simulate/rate-cards` | me | `ChargeSimulationRequest` → `ApplicableRateCards` with the broker and statutory cards for that event and date. Either card can be absent independently (W-780). | `ChargeSimulationService.rateCards` |
| `POST /api/v1/me/charges/simulate/brokers` | me | `BrokerComparisonRequest` → a `BrokerComparison` for each broker asked: its charges and the price that covers buying and selling after repricing the sale, for a buy, and for a sale that gives its lots (W-771, W-778, W-846); writes nothing | `ChargeSimulationController.compareBrokers`; `ChargeSimulationService.compareBrokers` |
| `GET /api/v1/me/charges/charge-schedules/{scheduleCode}` | me | → `ChargeScheduleResponse` | `controller/ChargeScheduleController.java:34` – `:37` |
| `GET /api/v1/me/charges/charge-schedules?broker=` | me | → every card of that broker, newest start first | `ChargeScheduleController.java:39` – `:42`; `repository/ChargeScheduleRepository.java:52` |
| `GET /api/v1/me/charges/charge-schedules/unverified` | me | → cards never checked, or checked more than 90 days ago | `ChargeScheduleController.java:51` – `:54`; `service/ChargeScheduleService.java:54`, `:114` – `:117` |
| `GET /api/v1/me/charges/charge-catalogue` | me | → the active codes, sorted by code | `ChargeScheduleController.java:56` – `:59`; `service/ChargeCatalogueService.java:30` – `:34` |
| `POST /api/v1/me/charges/charge-accounts` | me | `ChargeAccountRequest` → `ChargeAccountResponse`; registers a new account, and refuses one whose broker and demat id are on file (W-772) | `ChargeAccountController.register`; `ChargeAccountService.register` |
| `PUT /api/v1/me/charges/charge-accounts/{accountId}` | me | `ChargeAccountChanges` → `ChargeAccountResponse`; changes all but the broker, the number and what was billed (W-772) | `ChargeAccountController.change`; `ChargeAccountService.change` |
| `GET /api/v1/me/charges/charge-accounts` | me | → the caller's accounts with `nextFee` estimates (W-779): the first unbilled period to end from today on, whose fee covers any left unbilled before it (W-786) | `ChargeAccountController.accounts`, `AmcChargeService.nextFee` |
| `GET /api/v1/me/charges/user-charges?from=&to=&assetType=&instrumentKind=&search=&gapsOnly=&accountHolderId=` | me | → a page of `UserChargeResponse` with each stock’s current `instrumentKind` when known. History and totals accept the same optional kind filter before paging (W-777). The order is newest trade date first, the id breaking a tie; `search` keeps rows whose stock, trade id, broker or rate card contains it (W-660), `gapsOnly=true` those the engine could not fully price (W-664) | `controller/UserChargesController.java:45` – `:53`; `service/UserChargeService.java:78` – `:94` |
| `GET /api/v1/me/charges/user-charges/totals`, with the history's parameters (`ChargeHistoryFilter`, W-743) | me | → what the history adds up to over the same filters, by charge code (W-648), and what was traded, with the part whose charge is not known (W-768) | `UserChargesController.totals`; `service/ChargeTotalsService.java` |
| `GET /api/v1/me/charges/user-charges/transaction/{transactionId}` | me | → that trade's contract note, with the charge the user typed (W-770) | `UserChargesController.java:56` – `:59` |
| `GET /api/v1/me/charges/user-charges/gaps` | me | → rows the engine could not fully price | `UserChargesController.java:68` – `:71`; `UserChargeService.java:97` – `:99` |
| `GET /api/v1/me/charges/user-charges/reconciliation` | me | → computed against entered, per trade | `UserChargesController.java:84` – `:87` |
| `GET /api/v1/me/charges/user-charges/reconciliation/totals`, `…/rows?only=` | me | → that report's totals, and a page of its rows, all or only the `DIFFERENT` or `UNRESOLVED` ones (W-665). Each row names its stock (W-874); `notEnteredCount` counts the trades with no charge entered (W-872); a row not compared has a `notComparedReason` beside its `note` (W-921) | `UserChargesController.reconciliationTotals`, `reconciliationRows` |
| `POST /api/v1/admin/charges/charge-schedules` | admin | `ChargeScheduleRequest` → `ChargeScheduleResponse`; publishes, closing the incumbent | `controller/ChargeSchedulePublishingController.java:41` – `:45` |
| `PUT /api/v1/admin/charges/charge-schedules/{scheduleCode}/shipped` | admin | → `ChargeScheduleDrift`, the fields it changed (none when the stored card matches); applies the shipped file to the stored card (W-221) | `ChargeSchedulePublishingController.java:51` – `:56`; `service/ChargeSeederService.java:240` – `:297` |
| `PATCH /api/v1/admin/charges/charge-schedules/{scheduleCode}/close?endDate=` | admin | → the closed card | `ChargeSchedulePublishingController.java:58` – `:64` |
| `POST /api/v1/admin/charges/seed` | admin | → `ChargeSeedReport` | `ChargeSchedulePublishingController.java:69` – `:73` |
| `GET /api/v1/admin/charges/charge-schedules/drift` | admin | → `ChargeScheduleDrift` per shipped card that differs or is absent, with the stored and shipped value of each field (W-830; the scheme profiles' list too) | `ChargeSchedulePublishingController.java:88` – `:92` |
| `POST /api/v1/admin/charges/charge-schedules/preview` | admin | `ChargeScheduleRequest` → `ChargeSchedulePreview`: the card a publish would close (`closes`) and its last day (`closesOn`), or the refusal; writes nothing (W-759) | `ChargeSchedulePublishingController.java`; `service/ChargeScheduleService.java` |
| `GET /api/v1/admin/charges/charge-accounts/due?frequency=&billedThrough=` | admin | → the accounts a cycle would bill, each with `nextFee`: the amount a run through that day would charge, or no amount and the reason it would be skipped (W-754); writes nothing | `controller/AmcCycleController.java:40` – `:46` |
| `POST /api/v1/admin/charges/amc/impose?frequency=&billedThrough=` | admin | → the accounts it billed | `AmcCycleController.java:56` – `:62` |
| `GET /api/v1/admin/charges/user-charges/users/{email}/transaction/{transactionId}`, `…/gaps`, `…/reconciliation`, `…/reconciliation/totals`, `…/reconciliation/rows?only=` | admin | the `/me` reads, for one named user (W-874); an email with no account is refused (W-873) | `controller/UserChargesAdminController.java:23` – `:46` |

**A refusal's facts** (W-884, W-885) come beside its sentence as `refusal`. A rate card (`RateCardRefusal`): a `reason`, the card's `code`, every
problem of an invalid card (`problems`: `kind`, `chargeCode`, `field`, `says`; the sentence is the `says` joined), and each pair of cards whose days
collide (`clashes`). The fee calculator (`FeeCalculationRefusal`): a `reason`, the `field`, and for a purchase its place in `lots`, counted from 0. A demat
account (`DematAccountRefusal`): `ALREADY_REGISTERED` or `NOT_ON_FILE`. A scheme's own charges that are invalid stop the seed as a fault of the shipped
file (500), so their problems never reach a caller.

Every admin route also carries `@PreAuthorize("hasRole('SUPER_USER')")` on top of the zone's rule (`AmcCycleController.java:40`, `:56`;
`ChargeSchedulePublishingController.java:41`, `:48`, `:69`, `:88`; `UserChargesAdminController.java:30`, `:36`, `:42`).

**Refusals (400 unless said):**

| When | Message | Where |
|---|---|---|
| Simulate: no broker, asset type, event or date; quantity ≤ 0; no price or a negative one | "brokerName is required to pick a rate card", "assetType is required …", "event is required: …", "transactionDate is required: …", "quantity must be greater than zero", "price is required; it may be 0 for a free allotment", "price must not be negative" | `ChargeSimulationService.java:81` – `:89` |
| Simulate: a BUY or SELL with no stock code | "stockCode is required on a BUY or a SELL: it finds the scheme's own charges, such as an exit load" | `:98` – `:103` |
| Simulate: a lot with no date, acquired after the sale, quantity ≤ 0, negative price; lots not adding up to the quantity within 0.0001 | "every lot needs an acquisitionDate: …", "a lot acquired on … cannot be disposed of on …", …, "the lots supplied account for … units but the trade disposes of …" | `:113` – `:138` |
| A rule with a rate and a flat amount and no aggregator, at pricing | "Charge rule … declares both a rate and a flat amount but no aggregator, …" | `engine/ChargeEngine.java:380` – `:386` |
| The broker's card and the statutory card both declare a code | "Charge code … is declared on both the broker's card … and the statutory card …" | `ChargeEngine.java:277` – `:283` |
| A derived rule ordered before a base line from another source | "Charge rule … (order …) taxes …, which is priced after it …" | `ChargeEngine.java:237` – `:253` |
| Two cards equally specific with the same start date; two instrument profiles with the same start date | "More than one charge schedule is equally specific for …" / "More than one instrument profile is in force for …"; `refusal` is a `RateCardRefusal` `DAYS_OVERLAP` with each two that clash, and for profiles the stock's code (W-904) | `ChargeScheduleResolver.mostRecent`; `engine/ChargeInstrumentResolver.java:74` – `:79` |
| A negative rule amount; an expression that will not parse, will not evaluate, or gives a negative amount | "Charge rule … has a negative …. A charge cannot pay the user."; "Invalid charge expression: …"; "Could not evaluate …"; "Charge expression produced a negative amount: …" | `engine/ChargeAmounts.java:25` – `:31`; `engine/ChargeFormulaEvaluator.java:60` – `:63`, `:112` – `:133` |
| Publish: any card defect, all listed at once | "Charge schedule … is invalid: …; …" | `service/ChargeScheduleValidator.java:66` – `:78` (§5) |
| Publish: a card starting on or before the open card it would replace | "Charge schedule … starts on …, which is not after the open schedule …" | `ChargeScheduleService.java:138` – `:144` |
| Read or close an unknown card; close before its start | "No charge schedule with code …"; "Cannot close charge schedule … on …: that end date precedes its start date of …" | `ChargeScheduleService.java:83` – `:95` |
| History with one date bound, or `from` after `to` | "A date range needs both from and to, or neither"; "Date range starts after it ends: … is after …" | `UserChargeService.java:79` – `:84` |
| A contract note for a trade with no row | "No charges recorded for transaction …", with `refusal.reason` `NO_CHARGES_RECORDED` (`ChargeRecordRefusal`, W-901) | `UserChargeService.java:112` – `:116` |
| Register an account with no broker, demat id or frequency | the field named (W-358d4) | `dto/request/ChargeAccountRequest.java:17` – `:18` |
| A caller without `SUPER_USER` on an admin route | 403 | the zone; the `@PreAuthorize` above |

## 4. Stored data

PostgreSQL tables (W-337d2, D-947; Flyway `db/migration/brokercharges/V4__charge_catalogue.sql` and `V8__brokercharges.sql`). Primary keys are caller-assigned `VARCHAR(255)` with `@PrePersist` UUID default; all 5 tables embed `AuditColumns` (`created_by`, `updated_by`, `created_at`, `updated_at`).

**`charge_schedules`** (`entity/ChargeScheduleEntity.java:36` – `:111`), one rate card:
- **Key:** `schedule_code`, unique (`charge_schedules_schedule_code_idx`, `:44` – `:45`).
- **Scope:** `broker_name` (indexed; null on a statutory card), `asset_type`, `segment`, `exchange`, `plan_code`, `instrument_kind` (V80, W-651). Each left null matches anything (`:51` – `:76`).
- **Window:** `start_date` and `end_date`, both inclusive; a null end is the current card (`:68` – `:74`).
- **`status`:** `INACTIVE` means entered in error and unusable for any date; closing a card sets its end date and never its status (`:76` – `:78`).
- **`requires_instrument_profile`**, **`rules_json`** (`TEXT` via `ChargeRuleListConverter`, D-947 C1a), **`source_url`**, **`verified_on`**, and `AuditColumns` (`:80` – `:104`).

**A rule** (`entity/ChargeRule.java:32` – `:149`), serialized inside `rules_json` on a card or instrument profile: `code` (in the catalogue), `display_name`, `category`, `basis`, `side` (`BUY`, `SELL` or `BOTH`), `events`, `amount_basis` (turnover if absent, `:159` – `:161`), `rate`, `flat_amount`, `per_unit_amount`, `slabs[]` (`from_value` inclusive, `to_value` exclusive, `rate` or `flat_amount`; `entity/ChargeSlab.java:20` – `:34`), `slab_band_basis`, `base_codes`, `formula`, `eligibility`, `min_amount`, `max_amount`, `aggregator` (`MIN` or `MAX`), `dedupe_scope`, `rounding`, `per_lot`, `free_units_percent` (per-lot rules only, W-303b), `applies_to_corporate_actions`, `order`, `taxable`, `active`, `notes`.

**`charge_instruments`** (`entity/ChargeInstrumentEntity.java:37` – `:107`), a scheme's own charges and facts: `stock_code` and `start_date` unique together (`charge_instrument_scheme_idx`), `isin` (partial index where non-null), `name`, `asset_type`, `fund_category`, `equity_oriented`, `plan_type`, `amc`, `end_date`, `status`, `rules_json` (`ChargeRuleListConverter`), `source_url`, `verified_on`, `AuditColumns`.

**`charge_catalogue`** (`entity/ChargeCatalogueEntity.java:30` – `:69`): `code` (unique `charge_catalogue_code_idx`), `display_name`, `category`, `description`, `statutory_reference`, `status`, `AuditColumns`. Codes match `[A-Z][A-Z0-9_]*` (`service/ChargeCodes.java:25`, `:34` – `:48`).

**`user_charges`** + child tables **`user_charge_lines`** and **`user_charge_amounts`** (`entity/UserChargeEntity.java:46` – `:161`), one row per priced event:
- **Who:** `email` and `account_holder`, both encrypted and searchable (`SearchableColumn`, `:53` – `:61`).
- **The trade:** `broker_name`, `asset_type`, `segment`, `exchange`, `stock_code`, `transaction_id`, `order_id`, `event`, `transaction_date`, `turnover`, `quantity`.
- **The pricing:** `computed_on`, `resolution`, `schedule_id` / `schedule_code`, `statutory_schedule_id` / `statutory_schedule_code`, `instrument_id`, `lines` (eager `@ElementCollection` in `user_charge_lines`; `entity/ChargeLine.java:21` – `:56`), `amount_by_code` (eager `@ElementCollection` map in `user_charge_amounts`, D-947 C2a), `total_charges`, `AuditColumns`.
- **Indexes:** `user_charge_txn_idx (email, transaction_id)` unique; `user_charge_dedupe_idx (email, account_holder, broker_name, stock_code, transaction_date)`; `user_charge_history_idx (email, transaction_date DESC)` (`V8__brokercharges.sql:92` – `:94`).

**`charge_accounts`** + child table **`charge_account_billing_events`** (`entity/ChargeAccountEntity.java:42` – `:129`), one demat account: `email`, `account_holder` and `demat_account_id` (all three encrypted and searchable via `SearchableColumn`), `broker_name`, `plan_code`, `opened_on`, `amc_frequency` (`ANNUALLY` or `QUARTERLY`), `last_billed_through`, `billing_events` (eager `@ElementCollection` in `charge_account_billing_events`), `status`, `AuditColumns`. Unique index `charge_account_idx (email, broker_name, demat_account_id)`; `charge_account_amc_due_idx (amc_frequency, status, last_billed_through)` (`V8__brokercharges.sql:57` – `:58`).

**Embedded elsewhere:** `ChargeSummaryReport` (`amount_by_code`, `total_charges`, `last_updated_time`) sits in `portfolio`'s P&L document; `merge` folds one trade's amounts in and recomputes the total from the per-code amounts (`entity/model/ChargeSummaryReport.java:28` – `:72`).

## 5. Behaviour

**Pricing one event** (`engine/ChargeEngine.java:74` – `:111`):
1. **The broker's card.** Candidates are this broker's cards whose status is not `INACTIVE` (`ChargeScheduleRepository.findUsableByBroker`,
   held for all days, W-701) and whose window holds the trade date (`ChargeScheduleResolver.isInForce`). A card **agrees** when every scope field it sets equals the trade's and it has
   an active rule for the trade's event (`ChargeScheduleResolver.agrees`; W-304). Among those, the highest
   **specificity** wins: plan 16, exchange 8, segment 4, asset type 2, kind of instrument 1 (`specificity`); a tie goes to the later start
   date, and a remaining tie refuses (`mostRecent`). None agreeing: `NO_SCHEDULE`, no lines (`ChargeEngine.java:79` – `:86`).
2. **The statutory card**, the one naming no broker, chosen the same way (`ChargeScheduleRepository.findUsableStatutory`;
   `ChargeScheduleResolver.resolveStatutory`).
3. **The instrument profile**, looked up only when the broker's card `requires_instrument_profile`; the latest start date in force wins
   (`ChargeEngine.java:117` – `:132`; `ChargeInstrumentResolver.java:53` – `:81`). Its `equityOriented`, `fundCategory`, `planType` and
   `amc` become variables a rule can read (`ChargeEngine.java:142` – `:162`).
   **What is on file of the instrument** is read first, for a trade and the simulator alike (`engine/InstrumentAttributes.java`, W-651): its kind,
   which a card may name, and for an exchange-traded fund the holdings shares of the latest tax year on or before the trade's. A caller's own
   values for these are dropped. A statutory card naming `EXCHANGE_TRADED_FUND` charges no securities transaction tax on the purchase, and on
   the sale only when the shares make the fund equity-oriented, by limits on the card. With no shares on file the rule is not priced
   (`ChargeEngine.lacksFundShares`).
4. **The rules that apply**, from all three sources: active, naming the event, on the trade's side, and — for an allotment a corporate action makes, which is free —
   only those with `applies_to_corporate_actions` (`isFreeAllotment`, `:325`). A sale a corporate action causes, such as a buyback
   tender, is charged as any sale, and `#corporateActionType` lets a rule add to it: Zerodha's ₹20 order fee (W-212). One code from both the profile and a card: the
   profile's wins (`:269` – `:291`). Then **sorted by `order`**, the code breaking a tie (`:59` – `:61`).
5. **Each rule**, in that order: its eligibility predicate (absent means it applies, `ChargeFormulaEvaluator.java:75` – `:80`), then its
   basis's calculator, then **aggregator, then minimum, then maximum, then the rule's rounding** (`ChargeEngine.java:338` – `:373`). A
   per-lot rule runs once per lot (`:324` – `:336`).
6. **The total** is the sum of the rounded lines, rounded half-up to paise (`:103`). The resolution is `RESOLVED`, or names what was
   missing: `NO_STATUTORY_SCHEDULE` before `NO_INSTRUMENT_PROFILE` before `RULE_NOT_PRICED` (a rule priced at nothing for want of a
   fact, W-382b); with no lines, `CORPORATE_ACTION_EXEMPT` for such an allotment, else
   `NO_MATCHING_RULES` (`:178` – `:198`). The gaps report lists every resolution but `RESOLVED` and `CORPORATE_ACTION_EXEMPT`
   (`dto/enums/ChargeResolution.java:71` – `:72`).

**The seven bases** (`dto/enums/ChargeBasis.java:10` – `:43`), one calculator each; a basis with none, or with two, stops the start
(`engine/ChargeCalculatorRegistry.java:27` – `:50`). The shipped cards use TURNOVER (89 rules), FLAT (17), SCOPED_FLAT (7), DERIVED (7) and
SLAB (1) (grep of `data/charges/`).

| Basis | Amount | Where |
|---|---|---|
| `TURNOVER` | rate % × the context amount the rule names (turnover by default) | `engine/TurnoverChargeCalculator.java:33` – `:46` |
| `FLAT` | the flat amount | `engine/FlatChargeCalculator.java:27` – `:29` |
| `PER_UNIT` | per-unit amount × quantity | `engine/PerUnitChargeCalculator.java:28` – `:31` |
| `SLAB` | the band holding the band value (turnover, quantity, holding days or completed holding months; lower bound in, upper out): its flat amount, or its rate % × the amount basis | `engine/SlabChargeCalculator.java:38` – `:85` |
| `SCOPED_FLAT` | the flat amount, unless a row with that code above 0 already exists for the scope: per scrip per day, per day, or per order, always within one email, account holder (and broker) | `engine/ScopedFlatChargeCalculator.java:44` – `:85`; `repository/UserChargeRepository.java:27` – `:41` |
| `DERIVED` | rate % × the sum of the lines named in `base_codes` so far | `engine/DerivedChargeCalculator.java:37` – `:49`; `engine/ChargeAccumulator.java:41` – `:49` |
| `FORMULA` | a SpEL expression's value, in a context with no type, bean or constructor access | `engine/FormulaChargeCalculator.java:33` – `:35`; `ChargeFormulaEvaluator.java:142` – `:166` |

**Rounding** (`engine/ChargeRounding.java:36` – `:48`): `HALF_UP_2` (the default), `CEILING_2`, `HALF_UP_0` (to the rupee: STT and stamp
duty on the shipped cards), `NONE`. Amounts are `BigDecimal` inside the engine and stored as `double`.

**Per lot** (`ChargeEngine.java:414`): on a disposal, a per-lot rule sees each lot's quantity, a turnover of that quantity at the
**sale** price, and `holdingDays` and `holdingMonths` (completed calendar months) from the lot's acquisition date (W-303, W-303c). A scheme's
per-lot rule is the one in force on the day **the lot was bought**, since a fund changes its load for later investments only; a lot older than the
scheme's first profile takes the sale day's (`ruleOnPurchase`, W-303c C1a). The scheme's attributes, such as `equityOriented`, stay the sale day's. With `free_units_percent`, that share of what the lot was allotted
is never charged, and the lot's earlier sales use it first (`dto/context/LotSlice.java`, W-303b). The trade path passes the FIFO lots `portfolio` already matched
(`service/ChargeRecordingGatewayImpl.java:139` – `:147`).

**Validating a card** (`service/ChargeScheduleValidator.java:66` – `:339`), on publish and on seeding, every problem reported at once: a
start date, an end not before it, at least one rule, codes unique and catalogued, each basis's own parameter present, no negative amount, an
aggregator exactly when both a rate and a flat amount are set, bands without overlap or gap, a derived rule's bases declared earlier on the
card (on a statutory card, any catalogued code), and every expression parsing and naming only known variables (`:341` – `:349`). A
statutory card may not name a plan or require a profile (`:105` – `:114`).

**Publishing** closes the open card of the same scope on the day before the new one starts, in one transaction; a code already on file is refused, naming the `…/shipped` route
(W-221; it answered 500 before); publishing evicts both resolver caches (`ChargeScheduleService.java:65` – `:81`, `:119` – `:150`).

**Seeding** (`service/ChargeSeederService.java:124` – `:299`) runs only on `POST …/seed`, never at start. In order: the catalogue
(`data/charges/charge-catalogue.json`, 13 codes), the cards (86 files), then the instrument profiles (`data/charges/instruments/`, 35 files for 28 schemes).
A code or card already on file is **left alone**, and a stored card differing from its file is logged and listed as drift (`:174` – `:188`,
`:213` – `:231`). **Applying a shipped card** (`PUT …/charge-schedules/{scheduleCode}/shipped`, W-221) reads the file into the stored
card — id and audit trail kept — and answers the fields it changed; it refuses a code no file or no row has, a file that leaves a stored
field unstated, and a change that would make two cards of one scope overlap where they did not (an overlap already stored is left to its
own correction). Deploy runbook §3 holds the steps. Shipped cards with overlapping windows in one scope, an invalid card, or an unknown JSON key stop the run
(`service/ChargeScheduleWindows.java:34` – `:60`; `ChargeSeederService.java:102` – `:105`, `:194` – `:199`). A second run writes
nothing.

**Recording** (`service/UserChargeService.java:139` – `:172`): price, then write the row for `{email, transactionId}` — a new one, or the
existing one overwritten — **even when nothing was charged**, so the gap shows.

**The trade path** (`ChargeRecordingGatewayImpl.java:51` – `:77`): prices and records every trade (V2, the only flow since W-416c).
A pricing failure is rethrown naming the trade, and the trade is not saved (W-382b, D-1090). On a V2 buy, a computation that has a figure
replaces the entered charges as the lot's cost (`portfolio/trade/service/PortfolioService.java:571` – `:574`; `dto/context/ChargeComputation.java:37`
– `:39`).

**Broker comparisons (W-778).** On a purchase, `sellingCharges` quotes a same-day sale at the original price.
For `breakEvenPrice`, divide the purchase outlay plus the estimated sale fee by the units and round up to four decimals.
Reprice the sale at that price, preserving the lot's original cost. Repeat until proceeds cover the outlay and the new sale fee.
Return no estimate after 12 unsuccessful quotes, when either side is unresolved or when a stated basis cannot be inferred from price.
The result covers both legs. A discontinuous card can have a lower covering price.
On a sale that gives its lots (W-846), the outlay is each lot at its own price plus `buyingCharges`: each lot's purchase priced at this broker on
its own day's rates, for no named holder, since the purchase is on file and a once-a-day charge would read as taken. A lot of price 0 had no purchase.
Its search starts at the cost and goes up, so a high price typed for the sale does not raise the answer.

**Maintenance estimate (W-779).** The account list estimates one cycle from the day after the last covered day, or from opening.
The period ends a day before the next quarterly or annual anniversary of that start. The admin chooses the actual billing day.
An inactive account or one without a known start has no estimate. An unresolved charge gives a resolution and no amount.
The estimate uses the same engine and account facts as billing and records nothing.

**The AMC cycle** (`AmcChargeService.java:69` – `:160`): every `ACTIVE` account of the frequency whose `last_billed_through` is before
`billedThrough`, minus accounts held for erasure (`:87` – `:90`; `repository/ChargeAccountRepository.java:24` – `:26`). Each is priced as an
`AMC_CYCLE` event with no scrip and no turnover under the id `AMC-{dematAccountId}-{billedThrough}`. Only a `RESOLVED` result advances
the watermark and appends a billing event; any other leaves the period billable later (`AmcChargeService.java:102` – `:118`). See gap 6.
The cycle publishes `accountOpenedOn`, `accountCompletedYears` and `billingsPerYear`; the Zerodha and Upstox maintenance cards divide a year's ₹300
by the billings and charge nothing in a waived first year (W-209).

**The reconciliation** (`ChargeReconciliationService.java:50` – `:95`) pairs each row with its transaction's entered `brokerCharges`.
Rows that did not resolve, rows whose transaction is gone, and rows with no charge entered are listed with a note and left out of the totals.
A broker's file brings no charge and the trade stores 0, so 0 is read as none entered, typed or not (W-872). It also counts
transactions with no row.

### Worked examples (by hand; the tests assert these)

The shipped cards `zerodha-equity-delivery-2025-04-01.json` and `statutory-equity-delivery-2025-04-01.json`, rates in percent. Each line is
rounded by its own policy, and GST is 18 % of the rounded taxable lines.

| Line (order) | Rule | Delivery buy, 10 × ₹1,000 (turnover ₹10,000) | Delivery sale, 10 × ₹1,100 (turnover ₹11,000) |
|---|---|---|---|
| BROKERAGE (10) | FLAT 0 | 0.00 | 0.00 |
| STT (20) | 0.1 %, to the rupee | 10 | 11 |
| EXCHANGE_TXN (30) | 0.00297 % | 0.297 → 0.30 | 0.3267 → 0.33 |
| SEBI_FEE (40) | 0.0001 % | 0.01 | 0.011 → 0.01 |
| IPFT (50) | 0.0001 % | 0.01 | 0.011 → 0.01 |
| STAMP_DUTY (60) | 0.015 %, buy only, to the rupee | 1.5 → 2 | — |
| DP (70) | ₹13 per scrip per day, sale only | — | 13.00 |
| GST (100) | 18 % of BROKERAGE, EXCHANGE_TXN, SEBI_FEE, IPFT, DP | 18 % × 0.32 = 0.0576 → 0.06 | 18 % × 13.35 = 2.403 → 2.40 |
| **Total** | | **₹12.38** | **₹26.75** |

The other figures `ChargeGapAuditIntegrationTest` asserts:

| Scenario | Expected |
|---|---|
| A buy on 28 Feb 2026 and on 1 Mar 2026 | `ZERODHA_EQ_DELIVERY_2025_04` (its last day, the end inclusive), then `ZERODHA_EQ_DELIVERY_2026_03`, whose 0.0030699 % gives 0.30699 → EXCHANGE_TXN 0.31 |
| An NSE-only Zerodha delivery card, brokerage flat ₹5 | on NSE it outranks the general card (exchange 8 > 0): BROKERAGE 5, GST 18 % × (5 + SEBI 0.01) = 0.9018 → 0.90; on BSE the general card |
| Intraday buy, 10 × ₹1,000, through V2 | brokerage min(0.03 % × 10,000 = 3.00, 20) = 3.00, exchange 0.30, SEBI and IPFT 0.01, stamp 0.003 % = 0.3 → 0, GST 18 % × 3.32 = 0.5976 → 0.60: **₹3.92** on `ZERODHA_EQ_INTRADAY_2025_04`; the lot costs ₹3.92 |
| A Zerodha account billed annually through 31 Mar 2026, imposed twice | ₹300 + GST 18 % × 300 = 54: **₹354**, billed once |
| The open delivery card closed 1 Jul 2026, a buy on 1 Aug 2026 | `NO_SCHEDULE`, no lines (the maintenance card has no rule for a BUY); through V2 the trade saves and is listed in `/gaps` |
| The statutory delivery card closed 1 Jul 2026, a buy on 1 Aug 2026 | `NO_STATUTORY_SCHEDULE` on `ZERODHA_EQ_DELIVERY_2026_06`, no STT line |
| History from 2026-01-01 to 2025-01-01 | 400 "Date range starts after it ends: 2026-01-01 is after 2025-01-01" |
| Fund units: 60 bought 10 Apr 2025, 40 bought 10 Jun 2025, both at ₹100; 100 redeemed at ₹110 on 1 May 2026 | a tenth of each purchase goes free (W-303b): the 386-day lot pays 1 % × 54 × ₹110 = **₹59.40**, the 325-day lot 2 % × 36 × ₹110 = **₹79.20** |

## 6. Configuration

None: the engine always prices and records (W-442, D-1069 removed `app.charges.engine-enabled`, `shadow-recording` and
`authoritative`, which every profile shipped `true`). At start with **no card on file**, `ChargeReadinessAuditor` warns that every
trade will be `NO_SCHEDULE` and charged nothing (`config/ChargeReadinessAuditor.java:30` – `:41`): seed first (deploy runbook
§1B in tag `docs-history-m2`).

## 7. Tests

| Class | Cases |
|---|---|
| `ChargeEngineTest` | 73 |
| `ChargeSeederServiceTest` | 65 |
| `ChargesIntegrationTest` | 42 (routes; the scoped charge once per scrip per day, again for another scrip or another holder) |
| `ChargeScheduleValidatorTest` | 45 |
| `ChargeSimulationServiceTest` | 31 |
| `ChargeScheduleResolverTest` | 29 |
| `UserChargeServiceTest`, `ChargeScheduleServiceTest`, `AmcChargeServiceTest`, `ChargeFormulaEvaluatorTest`, `ChargeRecordingGatewayImplTest` | 21, 19, 16, 17, 15 |
| `ChargeRepositoryIntegrationTest`, `ChargeSummaryReportTest`, `ScopedFlatChargeCalculatorTest` | 18, 13, 13 |
| `ChargeGapAuditIntegrationTest` | 12 (§5) |
| `ExchangeTradedFundChargesIntegrationTest`, `InstrumentAttributesTest` | 3 each (W-651) |
| the other calculators, `ChargeInvariantTest`, `ChargeAccumulatorTest`, `ChargeRoundingTest`, `ChargeInstrumentResolverTest`, `ChargeCalculatorRegistryTest`, `ChargeFormulaEvaluatorSandboxTest`, `ChargeReconciliationServiceTest`, `ChargeAccountServiceTest`, `ChargeReadinessAuditorTest`, `ChargeCatalogueServiceTest`, `ChargeGoldenFileTest` | 1 – 11 each |
| `ShadowRecordingIntegrationTest`, `ChargeExtensibilityTest`, `ChargeIndexIntegrationTest` | the trade path end to end, a new charge as data, the indexes |
| others | `portfolio`'s tests of cost basis, the P&L charge summary and its rebuild |

Counts are `@Test` / `@ParameterizedTest` annotations per file (grep), not executions.

## 8. Known gaps (placed as W-382, D-908)

1. **Fixed by W-382a (D-1071): `/simulate`, a `/me` route, took the user from the body.** The caller now comes from the token
   (`controller/ChargeSimulationController.java:39`); a body naming `email` answers 400 (`CallerMistakeIntegrationTest`). `accountHolder`
   stays (C1a): it reaches only the caller's own charges.
2. **Fixed by W-382b (D-1090): a charge priced at nothing was reported as priced.** A slab rule whose bands do not hold the
   value, a derived rule with no base codes and a turnover rule (non-zero rate) on an amount the trade does not carry now record the rule
   as not priced (`ChargeAccumulator.notPriced`), and the computation is `RULE_NOT_PRICED`, which `/gaps` lists; the other lines and
   the total stay. The validator also refuses a slab rule whose lowest band starts above the basis's floor or whose top band is closed.
3. **Fixed by W-382b (D-1090): the trade path swallowed a pricing failure.** Pricing runs in the trade's transaction, so a failure
   marked it rollback-only and the trade was not saved anyway (probed: a 500 and nothing stored); the gateway now rethrows naming the
   trade, a data-access failure as itself. `ChargeIndexInitializer` no longer exists.
4. *Fixed by W-382c (D-1100).* Javadoc that was no longer true: routes and types gone from `src/main` (`/broker-charges/amc/impose`,
   `AssetManagementDetails`, `/user-broker-charges`), "no statutory card ships until W-163b" (eight ship), an `EQUITY` gate and Phases A – C
   that are gone, and Javadoc blocks stacked on one member (`AmcChargeService`, `ChargeScheduleService`, `ChargeScheduleValidator`).
5. *Fixed by W-382f (D-1153).* `ChargeResolution.PROVISIONAL`, which nothing set since `731c30f4`, is removed, with its place in
   `UNRESOLVED`; the owner's read-only count found no `user_charges` row carrying it on dev, staging or prod (2026-12-02).
6. *Closed by record (D-1136).* **An AMC cycle bills one charge per run, whatever the span** (`AmcChargeService.java:91` – `:113`).
   Owner ruling: keep one charge per run — AMC is admin-triggered once per billing cycle, not an automatic multi-period back-billing engine.
7. *Closed by W-382d (D-1104).* The verification window reads `LocalDate.now(clock)` (`ChargeScheduleService.java:116`); its 90 days stay a
   constant, since no caller needs them to differ (its Javadoc, `:51`; owner, Q3a). `computedOn` and the charge summary's `lastUpdatedTime`,
   which read the machine's clock through `TLocalDateTime.now()`, now take the `Clock` too, and `ArchitectureTest` refuses any bare `now()`.

8. *Fixed by W-382e (D-1139).* Eight requests added (`Charges Engine/`): the six below, and two found at the build — `GET /me/charges/charge-schedules/{scheduleCode}` and `GET /me/charges/charge-accounts` (only the `POST` on that path had one).
   **Six routes have no request in `api-collection/`** (grep of the gitlink at `41a7123`): `POST …/seed`, `GET …/charge-schedules/drift`,
   `GET …/charge-accounts/due` and the three `…/user-charges/users/{email}/…` reads. A manual tester cannot call them from the collection,
   and `ApiCollectionContractIntegrationTest` checks only the requests that exist.

**Limits by design**, carried from the retired design's list and checked against today's code (the ones no longer true are in D-909):
- **A charge levied once per window is not a cap on a sum.** `DedupeScope` suppresses a repeat; a "most ₹X a day across all trades"
  rule cannot be written (`dto/enums/DedupeScope.java:6` – `:8`). Nor can a charge on cumulative monthly turnover, or one that accrues
  daily on an open position (MTF interest): every charge is priced at an event.
- **A card or profile written straight to the repository is not seen** for up to 5 minutes, unless the caches are evicted: only publishing, closing and
  seeding evict (`ChargeScheduleService.java:77`, `:99`; `ChargeSeederService.java:135` – `:136`), and nothing but the seeder writes a
  profile (grep for `ChargeInstrumentRepository`: the resolver, the seeder, the repository).
- **28 schemes have profiles** (`data/charges/instruments/`), keyed on a short `stock_code` (`ChargeInstrumentEntity.java:58` – `:60`);
  a sale of any other fund is `NO_INSTRUMENT_PROFILE`; a purchase is priced, since a profile charges a sale alone (W-666). **No card starts before 2025-04-01** (the file names), so an earlier trade is
  `NO_SCHEDULE`, by ruling (W-440 C9a, D-1057; W-383 removed, D-1185). A fund held under another code finds its profile
  by an ISIN the registry (`instrument_aliases`) names for that code (W-452, D-1186).
- **Trades stored before the engine priced them keep their charges** and are never re-priced (ADR-32, §10).

*Fixed 2026-12-22 (D-1537):* the resolver caches hold at most 10,000 answers each, for 5 minutes (`engine/ResolutionCache.java`, W-307), and a
maintenance run locks the accounts it bills, so two overlapping runs bill once (`ChargeAccountRepository.findDueForAmcLocked`, W-308).

## 9. Not covered here

- Lots, FIFO matching, the two trade flows and the P&L hierarchies the charge summary sits in: `portfolio`.
- What each shipped rate means and where it came from: the card's own `notes` and `source_url`, and
  `docs/taxplanning-build/sources/2026-10-28-statutory-charge-rates.md` for the statutory rates.
- Seeding a database at deploy: `docs/taxplanning-build/post-deployment-runbook.md` §1B.

## 10. Names the code cites from the retired design

The design (`docs-history-m1:docs/charges-engine/`) numbered its decisions, criteria and defects. These are the ones the code still
cites, each as the design stated it, with what holds today where that differs.

| Name | What it says | Today |
|---|---|---|
| ADR-12 | Superseding a card closes its date window; it never changes its status. `INACTIVE` means entered in error; a closed card still prices a trade dated inside its window | as decided (`ChargeScheduleEntity.java:30` – `:38`) |
| ADR-15 | Engine arithmetic is `BigDecimal`; amounts are `double` only where stored | as decided (§5) |
| ADR-18 | Phase A shipped placeholder rates, so AC-2 waited until they were real | superseded: every shipped card carries `verifiedOn` and its sources in `notes` |
| ADR-24 | A missing instrument profile is recorded (`NO_INSTRUMENT_PROFILE`), never fatal; expression variables are checked against an allow-list | as decided (`ChargeEngine.java:117` – `:132`; `ChargeScheduleValidator.java:341` – `:349`) |
| ADR-27 | Seeding is an authenticated call, `SUPER_USER`, never a start-up side effect; every document names who wrote it | as decided (§5) |
| ADR-29 | One registry of every instrument the application recognises; uploads are checked against it, and charge profiles key off its canonical code | built: the registry is `instrument_aliases` (W-440b, D-1055); a profile is found by the instrument's ISIN, else by `stock_code` (W-452, W-650f) |
| ADR-32 | Turning on `authoritative` changes new trades only; stored transactions keep their charges and are never re-driven (owner, 2026-09-09) | as decided |
| AC-1 | A new charge type is added by editing seed JSON only, no `.java` change | `ChargeExtensibilityTest` |
| AC-2 | A delivery trade on a seeded card matches a real contract note within ₹0.01 | the rates' sources are in each card's `notes`; re-checking is the 90-day `unverified` list (§3) |
| AC-4 | A second sale of the same scrip on the same day charges no second DP; a different scrip does | `ChargesIntegrationTest` |
| AC-6 | A fund redeemed within 365 days attracts exit load; held longer, it does not | built to the scheme's own terms, 2 % to day 365 and 1 % to day 730 (W-303b): `instruments/parag-parikh-flexi-cap-2025-04-01.json`; §5's example |
| AC-8 | Publishing over an open card of the same scope closes it; both stay readable, the older for earlier dates | §5 |
| AC-9 | A card whose GST rule names an unknown base code is refused at seeding, readably | §5 |
| AC-10 | A buy's lot cost is the engine's total, not the number the user typed | `authoritative`, V2 only (§6) |
| AC-12 | No card matching is no charge and no exception, with a warning logged | `NO_SCHEDULE` (§5) |
| FR-8 | Every asset type goes through the engine; one with no card produces no lines | as stated (`ChargeRecordingGatewayImpl.java:35` – `:40`) |
| OD-8 | Run the shadow phase before the cutover, to compare computed with typed charges | ran; the typed figures held almost nothing to compare (ADR-31), so the engine was checked by other means |
| CE-5 | "Clear all records" did not erase everything a user owns | closed by the account erasure (W-237d; W-264b, D-611) |
| D1 | GST was charged on a sum that included STT and stamp duty | fixed: GST names its base codes (`DerivedChargeCalculator.java:37` – `:49`) |
| D6 | Publishing a new card threw unless the old one was closed first | fixed: publishing supersedes (§5) |
| D7 | A rule with a rate and a flat amount and no aggregator charged 0 | fixed: refused (§3) |
| D10 | The DP charge was keyed without the account holder, so two holders' debits were charged once | fixed: the holder is in every scoped key (§5) |
| PRD §4.4 | Exit load is a "% of redemption value, conditional on holding period (e.g. 1% if held < 365 days)" | as stated (W-303; §5) |
| tech-spec §4.6.2 | When a card and a profile declare one code, the profile's rule wins and the card's is skipped | as stated (`ChargeEngine.java:269` – `:291`) |
| tech-spec §5.5 | Modifiers in one order: aggregator, minimum, maximum, then rounding, applied by the engine, not the calculators | as stated (`ChargeEngine.java:351` – `:373`) |
