# Module `portfolio` — trades, holdings and what they earned

> W-357b7a (D-911), written from the code at `review/taxplanning` on 2026-11-22. Every claim cites the line it was read from; a bare
> path is under `src/main/java/com/thiru/wealthlens/portfolio/`. Template: `docs/taxplanning-build/plans/W-357b.md` (tag `docs-history-m3`) C2a. This
> doc was written in two parts (D-910): **trades and holdings** (W-357b7a, D-911) and **outcomes and reports** — `profit_and_loss`,
> `trade_outcomes`, analytics, the export, the property sale (W-357b7b, D-912). It also holds the hand-worked
> figures `ProfitAndLossGapAuditIntegrationTest` asserts (§5), moved here from W-264d's plan, which W-357b7b removed with its review
> (both readable in git history, e.g. `git show a382d351:docs/taxplanning-build/plans/W-264d.md`). The trade ledger's design notes,
> `docs/trade-ledger/`, were deleted by W-357b7c (D-913) and are readable at tag `docs-history-m1` (their last form at `b72507b9`); the
> code cites that design by name (TL-6 – TL-8, B-4 – B-8), and §10 says what each name means.

## 1. Purpose

`portfolio` is the domain centre: a user's trades (`transactions`) and the lots they leave behind (`assets`). A trade enters through one
flow, V2: its route, a spreadsheet upload's rows (W-416b, D-1188) or a broker import's rows; V1 was removed by W-416c (D-1193). It is checked, de-duplicated, has any corporate action due before it applied
first, then it changes the user's lots. A buy makes or grows a lot; a sale consumes lots oldest first. The charge engine
(`portfolio.charges`) prices it on the way. A sale leaves **outcome rows** (`trade_outcomes`), one per lot it consumed, and folds into the
user's yearly **P&L** (`profit_and_loss`). The outcome rows are also what the tax side reads, as the capital-gains summary.

## 2. Boundaries

- `CLOSED` module, `allowedDependencies = {"shared", "identity :: erasure"}` (`package-info.java`; W-693, D-1658).
- **`tax` sees only three named interfaces**, marked on the types: `holdings` (`OpenLotsService`, `AccountHolders`, `HeldTradeService`
  and the three events), `instruments` (`InstrumentService`, `InstrumentFundSharesService`) and `gains` (`CapitalGainsSummaryService`,
  `IntradayTradesService`), each with the values it answers. No repository and no stored row is among them.
- **It calls** `TradeCorporateActions` to identify due actions (`trade/service/TradeCorporateActions.java:37`) and `portfolio.charges` through `ChargeRecordingGateway`
  (`trade/service/PortfolioService.java:70`, `:480`, `:663`); `portfolio.charges`' `UserChargeService` and `ChargeAccountService` on erasure
  (`trade/service/UserRecordsErasureService.java:50` – `:51`).
- **Called by** `portfolio.template` (the upload template, `EntityExportService.template()`, and its columns, `AssetRequestParser.columns()`),
  `portfolio.event` (it rewrites lots and transactions on a perform), and `portfolio.charges` (it reads `transactions` for the
  reconciliation).
- **Read by** `tax.planning`, which takes a year's capital gains from `CapitalGainsSummaryService.summaryFor`
  (`CapitalGainsAdapter`) and what is still held from `OpenLotsService.openLots` (`HeldAssetsViewService`).
- URL segment `portfolio` (`shared/web/ApiZones.java:26` – `:27`).

## 3. Routes

| Method and path | Zone | Body → answer | Where |
|---|---|---|---|
| `POST /api/v1/me/portfolio/transaction/v2` | me | `AssetRequest` → text; while trades of its stock, broker and holder wait for an answer, 400 with `refusal`: `TRADES_WAITING`, the stock and `pendingTradeIds` (W-829); a trade that says something wrong or leaves it out has the `reason`, the `field` to correct and, for the exchange, `acceptedExchanges` (W-855); one that does not agree with its stock's type or ISIN on file has an `InstrumentRefusal`, as a movement or a move has (W-862) | `trade/controller/PortfolioController.java:38` – `:41`; V2 (§5) |
| `POST /api/v1/me/portfolio/transactions/uploads?quarter=` | me | an Excel `file` → text: recorded, repeated; W-724 removes it | `PortfolioController.uploadTransactions` |
| `POST /api/v1/me/portfolio/transactions/template-imports?quarter=` | me | the same file → `TemplateImportAnswer`: `recorded`, `alreadyRecorded`, `held` (W-861). A sheet refused has `SheetRefusal`: the reason, the spreadsheet's row, the column and the words accepted (W-859) | `PortfolioController.importTemplate`; `PortfolioService.importTemplate` |
| `POST /api/v1/me/portfolio/transactions/broker-imports` | me | multipart `file` (a Zerodha tradebook, an Upstox statement or a Fyers CSV), `brokerName`, `accountHolderId` (absent: the own holder), `exchangeName` (Fyers only), repeatable `ipoCreditDate` (`SYMBOL:yyyy-MM-dd`, each Zerodha IPO row's depository credit date) → text: recorded, already recorded, held (a row of any kind whose stock is not on file, W-650d); IPO credits counted apart | `importing/controller/BrokerImportController.java`; `importing/service/BrokerTradebookImport.java`, `importing/service/BrokerCreditImport.java`, `importing/service/parser/ZerodhaTradebook.java` (W-440c1, W-540l2) |
| `POST /api/v1/me/portfolio/tradebook-checks` | me | `file`, `brokerName`, `accountHolderId`, `exchangeName` as an import takes them → `TradebookCheck`: each trade, and whether it is already recorded; records nothing (W-725) | `BrokerImportController.java`; `BrokerTradebookImport.check` |
| `POST /api/v1/me/portfolio/tradebook-imports` | me | the same parts → `TradebookImportAnswer`: the counts, the stocks refused (`refusals` in words; `refusedStocks` with the stock, row, rows left out and reason code, W-824) and the same words (W-722); the text route goes with W-724. A file that is not read answers 400 with a `FileRefusal` (reason, sheet, row, column; W-823), one that is not imported with an `ImportRefusal` (reason, row, stock, day; W-825), or the movement's own `EntryRefusal` for an IPO row. Each refused stock gives its `stockName` on file (W-928) | `BrokerImportController.java`; `importing/service/BrokerTradebookImport.java` |
| `GET /api/v1/me/portfolio/covered-periods/by-account` | me | → `List<AccountCoverage>`: every broker and holder with a file on record (W-723); `accountHolderName`, and `stockName` on each waiting sale (W-928) | `BrokerImportController.java`; `holding/service/CoveredPeriods.java` |
| `POST /api/v1/me/portfolio/holdings/reconciliations` | me | multipart `file` (a Fyers holdings statement, a Zerodha Console holdings workbook or an Upstox holdings statement), `brokerName`, `accountHolder` → `HoldingsReconciliation`: statement date, `recordedThrough`, `tradeDatesAfterStatement`, one line per instrument (`EQUAL`, `QUANTITY_DIFFERS`, `ONLY_AT_BROKER`, `ONLY_IN_APP`, `UNREGISTERED`), with the `stockName` and `instrumentKind` on file and, beside `isinNotice`, both ISINs as `isinMismatch` (W-924); read-only; a statement that is not read gives a `FileRefusal` (W-823) |
| `POST /api/v1/me/portfolio/holdings/openings` | me | multipart `file`, `brokerName`, `accountHolderId`, `acquiredOnOrBefore`, `confirm`, `allowUnknownCost` → `HoldingsOpeningResponse`: the positions opened and the rows `skipped`, each with a `reasonCode`; a statement refused whole gives an `OpeningRefusal` (reason, day; W-826) or a `FileRefusal` | `holding/controller/HoldingsOpeningController.java`; `holding/service/HoldingsOpeningService.java` (W-591) | `holding/controller/HoldingsReconciliationController.java`; `holding/service/HoldingsReconciliationService.java`, `importing/service/parser/FyersHoldings.java`, `importing/service/parser/ZerodhaHoldings.java`, `importing/service/parser/UpstoxHoldings.java` (W-355a – c; D-1181 – D-1183) |
| `GET /api/v1/me/portfolio/broker-import-starts` | me | → `List<BrokerImportStartResponse>` (broker, holder id, `startsOn`), one for each start set, by broker, with `accountHolderName` (W-928) | `BrokerImportController.java`; `importing/service/BrokerImportStartService.java` (W-704) |
| `PUT /api/v1/me/portfolio/broker-import-starts` | me | `BrokerImportStartRequest` (broker, holder, `startsOn`) → text; set once, a different date refused with `IMPORT_START_ALREADY_SET` and the day (W-825) | `BrokerImportController.java`; `importing/service/BrokerImportStartService.java` (W-440c1, C8a) |
| `GET /api/v1/admin/portfolio/instruments` | admin | optional `search` (code, name or identifier), `stockCodes` (only these codes, W-696) and `unconfirmedOnly` → those still to be confirmed first (W-684), a page of `InstrumentResponse`: what each stock, fund or bond is (kind, a bond's facts and maturity) and what names it | `instrument/controller/InstrumentAdminController.java`; `instrument/service/InstrumentService.java` (W-650b, W-650f) |
| `GET /api/v1/me/portfolio/instruments?search=` | me | part of a code, a name or an identifier → a page of `InstrumentChoice` by stock code: the code, name, kind and every ISIN with its days; only those with an ISIN on file, so a deposit or policy another user typed is never shown (W-736) | `instrument/controller/InstrumentSearchController.java`; `InstrumentService.choices` |
| `POST /api/v1/admin/portfolio/instruments/proposals` | admin | multipart `files` (NSE's, BSE's and AMFI's lists) → `InstrumentProposals`, with `onFile`, what each proposed stock has now (W-853), and for each `unsettled` one a `code` (`UnsettledReason`: `HELD_ISIN_NOT_LISTED`, `STOCK_CODE_TAKEN`, `NOT_LISTED`, `KIND_NOT_STATED`, `KINDS_DIFFER`) beside the sentence, the `kinds` that disagree and `takenStockCode`, the stock that already has the listed code (W-915); stores nothing; a list that is not read gives `InstrumentListRefusal`: the reason, the file and the row (W-880) | `instrument/service/InstrumentProposalService.java` (W-650c) |
| `POST /api/v1/admin/portfolio/instruments/confirmations` | admin | `{"instruments": [InstrumentConfirmationRequest]}` → `InstrumentResponse` each: the one way in for a stock, fund or bond (W-782), its kind, what a fund holds (`underlying`, W-784), an identifier, an ISIN's days, a bond's facts and a maturity; refused whole, with `InstrumentEntryRefusal`: the reason, the stocks, the ISINs or names at fault and the type on file (W-880) | `instrument/service/InstrumentConfirmationService.java` (W-650c, W-650f) |
| `POST` / `GET /api/v1/admin/portfolio/instrument-fund-shares` | admin | `InstrumentFundSharesListRequest` → `FundSharesRegistration` (created, skipped); a page of `InstrumentFundSharesResponse` — each fund's holdings shares per tax year, in basis points, which the capital-gains bucket of a fund's or an exchange-traded fund's sale carries (without them `CapitalGainsSummaryService` lists the sale as lacking them, W-650a, W-650h). A refusal gives `StockFactRefusal`: the reason, the fund and the year (W-881) | `instrument/controller/InstrumentFundSharesAdminController.java`; `instrument/service/InstrumentFundSharesService.java` (W-437a, D-1073) |
| `GET /api/v1/me/portfolio/deletion-preview` | me | → `UserRecordCounts`: how many rows the `DELETE` below would delete, by table (W-745) | `PortfolioController.java`, `previewDeletion`; `UserRecordTotals.java` |
| `POST /api/v1/me/portfolio/reset` | me | → `UserRecordCounts`: the same deletion as the `DELETE` below, answering how many rows of each table went (W-936) | `PortfolioController.java`, `resetPortfolio`; `UserRecordsErasureService.java` |
| `DELETE /api/v1/me/portfolio` | me | → text: "Your records and transactions were deleted successfully"; a failure answers 500 and erases nothing (one transaction, W-385f) | `PortfolioController.java`, `deleteAllRecords`; `UserRecordsErasureService.erase` |
| `GET /api/v1/me/portfolio/stocks` | me | → `AssetResponse` per holding (stock, broker, holder), with its current registered `instrumentKind` when known (W-774), charges and the first and last day it was traded (W-661) | `PortfolioController.java:76` – `:79`; `trade/service/PortfolioQueryService.java:62` – `:87` |
| `GET /api/v1/me/portfolio/mutual-funds` | me | → the same, mutual funds only | `PortfolioController.java:81` – `:84`; `PortfolioQueryService.java:181` – `:188` |
| `POST /api/v1/me/portfolio/stocks/search` | me | `BulkGetRequest` (`dateRange`) → holdings bought in the range | `PortfolioController.java:86` – `:90`; `PortfolioQueryService.java:89` – `:103` |
| `GET /api/v1/me/portfolio/stocks/{stockCode}` | me | → that stock's lots, oldest first, each with its current `instrumentKind` when known, its charges, what is left of it and the entry it came from (`quantity`, `acquisitions`, W-721) | `PortfolioController.java:92` – `:96`; `PortfolioQueryService.java:44` – `:60` |
| `POST /api/v1/me/portfolio/assets/search` | me | `BulkGetRequest` (`queryFilters`) → matching lots | `PortfolioController.java:99` – `:103`; `PortfolioQueryService.searchAssets`, a JPA `Specification` built by `QueryBuilder` (W-337e, W-663; `anyOf` groups) |
| `GET /api/v1/me/portfolio/holding-entries?ids=` | me | → a page of `HoldingEntryResponse`, newest first: every trade, security movement and custody transfer, told apart by `kind`, each with `cashRecord` (`RECORDED`, `NONE`, `NOT_RECORDED`); with `ids`, at most 200, those entries alone (W-668); narrowed by the optional `stockCode`, `brokerName` (a transfer matches by either of its brokers), `accountHolderId`, `kind`, `instrumentKind` from the current register (W-776), and `from` with `to`, both ends kept (W-713); by `search`, every word in the stock's code or name; by `side`, trades bought or sold; and by `fromCorporateAction`, the trades a corporate action made or everything else (W-832); each entry says what its stock is, `instrumentKind`, null while no kind is on file (W-913; the workbook has no such column); each names its holder in `accountHolderName`, all read together (W-929), as their lots are (W-935) | `holding/controller/HoldingEntriesController.java`; `holding/service/ledger/HoldingLedger.java` (W-540q11) |
| `GET /api/v1/me/portfolio/holding-entries/totals` | me | the same parameters but `ids` → `HoldingEntryTotals`: how many entries, their first and last day and brokers, and what was bought, sold and charged in all, by quarter and by day (`days`, W-833), price times quantity of trades alone (W-715) | `HoldingEntriesController.java`; `holding/dto/HoldingEntryTotals.java` |
| `GET /api/v1/me/portfolio/holding-entries/removed` | me | the same parameters but `ids` → a page of `RemovedEntryResponse`: each removed trade, movement and transfer as an `entry`, with `removedAt` and any `reason`, the latest removed first; an opening position a later import explained is here too, with no reason (W-834); each names its holder in `accountHolderName`, all read together (W-929) | `HoldingEntriesController.java`; `holding/service/ledger/HoldingLedger.java` |
| `GET /api/v1/me/portfolio/holding-entries/download` | me | the same parameters but `ids` → an `.xlsx` of every matching entry, every column, oldest first (W-713) | `export/controller/EntityExportController.java`; `EntityExportService.holdingEntries` |
| `GET /api/v1/me/portfolio/holding-entries/{id}` | me | → one entry of any kind, by the id a holding's `acquisitions` names; 404 for an unknown, voided or other user's | the same |
| `PUT /api/v1/me/portfolio/holding-entries/{id}/share-evidence` | me | Replace a company share's seller evidence or acquisition history on a live trade or credit. Returns `RecordedShareEvidence`: the evidence and `salesNotTraced` (W-752). A refused history has `refusal.reason` (`ShareEvidenceRefusal`, W-857). | `trade/controller/ShareEvidenceController` |
| `GET /api/v1/me/portfolio/transactions` | me | optional `search`, every word in the stock's code or name, the broker, buy or sell, or the day (W-683) → trades only (shares also arrive by allotment, gift and transfer: `holding-entries`): a page of `TransactionResponse`, newest first, each with its charges and its stock's `instrumentKind` (W-913) | `trade/controller/TransactionController.java:32` – `:35`; `trade/service/TransactionService.java:128` – `:163` |
| `POST /api/v1/me/portfolio/transactions/search` | me | `BulkGetRequest` → a page of matches | `TransactionController.java:26` – `:30` |
| `GET /api/v1/admin/portfolio/users/{email}/stocks`, `…/mutual-funds` | admin | one user's holdings; as every admin route that names a person, refused for an email with no account (W-873) | `holding/controller/HoldingsAdminController.java:21` – `:37` |
| `GET /api/v1/admin/portfolio/users/{email}/holding-entries` | admin | the parameters of `/me`'s list but `ids` → that user's entries, the same page: where a correction of a trade starts (W-753) | `holding/controller/HoldingsAdminController.java` |
| `POST /api/v1/admin/portfolio/stock-codes/{stockCode}/fold/preview` | admin | `StockCodeFoldRequest` → the `StockCodeFold` counts the fold would answer, or its refusal; the fold is run and undone (W-755). A refusal, as of the fold and of a recorded rename, gives `StockMoveRefusal`: the reason, both codes and the years or days both have (W-881) | `instrument/service/StockCodeFoldPreview.java` |
| `GET /api/v1/me/portfolio/profit-and-loss?financialYear=` | me | → `ProfitAndLossResponse` for that year, empty when none; each of its `unknownCostSales` gives the stock's name, `brokerName` and `accountHolderId` (W-914) | `PortfolioController.java:53` – `:57`; `profitloss/service/ProfitAndLossService.java:239` – `:249` |
| `GET /api/v1/me/portfolio/profit-and-loss/every-holder?financialYear=` | me | → `ProfitAndLossResponse` of every account holder added into one, naming none (W-728) | `PortfolioController.java`; `profitloss/service/EveryHoldersProfits.java` |
| `GET /api/v1/me/portfolio/profit-and-loss/years` | me | optional `accountHolderId` → the financial years with figures, newest first (W-728) | `PortfolioController.java`; `ProfitAndLossService.financialYears` |
| `GET /api/v1/me/portfolio/analytics/portfolio-summary`, `…/asset-allocation`, `…/performance-metrics` | me | → the summary, the split by asset type (add `splitByKind=true` on allocation to split each type by current `instrumentKind`, W-773), the win and loss figures, a sale counted once however many lots it took (W-839), the best and worst stock by name (W-662); each figure here and in the two rows below covers every holder, or the one `accountHolderId` names (W-708); stocks of unknown cost are left out and named (W-709), with `stockNames`, the name on file by code (W-840, W-845) | `profitloss/controller/AnalyticsController.java:30` – `:43`; `profitloss/service/AnalyticsService.java:49` – `:200` |
| `GET /api/v1/me/portfolio/analytics/allocation-by-underlying` | me | optional `accountHolderId` → `List<UnderlyingAllocation>`: what the money is in at known cost, the largest first, a gold fund and a gold bond both `GOLD`; `underlying` is null for funds nobody has said the holding of (W-785); `stockNames` names its `unknownCostStocks` (W-845) | `profitloss/controller/AnalyticsController.java`; `AnalyticsService.allocationByUnderlying` |
| `GET /api/v1/me/portfolio/analytics/trade-activity?from=&to=` | me | → the recorded trades' counts, rupees and charges, by broker, exchange, asset type and month, plus `byInstrumentKind` with purchases and sales grouped by asset type and registered kind (W-775), and each sold stock's profit (W-649) with its `instrumentKind` (W-913); `intradayProfitByStock`, the same for squared-off same-day trades, with `stocksNotSquaredOff` for a day whose bought and sold shares differ (W-838); and `stockNames` for the stocks left out (W-840) | `AnalyticsController.getTradeActivity`; `trade/service/TradeActivityService.java` |
| `POST /api/v1/me/portfolio/analytics/xirr` | me | `XirrRequest` (`currentPrices`) → `XirrResponse` with `coverage` (W-781), whose `stockNames` gives the name of each stock left out (W-840); with no return, `xirr` is 0, `converged` false and `noReturnReason` says why (W-848), a rate the search does not meet included (W-871) | `AnalyticsService.calculateXirr` |
| `POST /api/v1/me/portfolio/stocks/download` | me | `EntityExportRequest` (`entityName`, `selectedColumns`, `queryFilters`) → an `.xlsx`. For `assets` alone, `search` (each word in the code or name) and `instrumentKind` narrow the rows as the page does; another list sent either is refused with `FILTERS_NOT_TAKEN` (W-932). | `export/controller/EntityExportController.java:25` – `:30`; `export/service/EntityExportService.java:45` – `:79` |
| `POST /api/v1/me/portfolio/properties/sales` | me | `PropertySaleRequest` → text "Property sale recorded: …" | `trade/controller/PropertySaleController.java:22` – `:25`; `trade/service/PropertySaleService.java:65` – `:75` |
| `POST /api/v1/me/portfolio/property-sales`, `DELETE …/property-sales/{id}` | me | the same entry and removal, answering the `PropertySaleResponse` recorded (201) or removed (W-933) | `trade/controller/PropertySaleController.java`; `trade/service/PropertySaleService.java` |
| `GET /api/v1/me/portfolio/properties/sales` | me | → a page of `PropertySaleResponse`, each naming its `accountHolderId` (W-707); optional `search` and `acquisitionMode`, matched by the database (W-729) | `trade/controller/PropertySaleController.java` |
| `GET /api/v1/me/portfolio/properties/sales/totals` | me | the same `search` and `acquisitionMode` → `PropertySaleTotals`: how many sales match, over every page, and what they add up to: cost, sale price and the expenses on each side, as entered (W-837) | `trade/controller/PropertySaleController.java`; `trade/dto/PropertySaleTotals.java` |
| `GET /api/v1/admin/portfolio/instrument-valuations` | admin | → a page of `InstrumentValuation`, by stock code, day, then exchange (W-705). A refused `POST` gives `StockFactRefusal`: the reason, the stock and the day (W-881) | `instrument/controller/InstrumentValuationAdminController.java` |
| `POST /api/v1/me/portfolio/pending-trades/release` | me | `PendingTradeReleaseResponse` keeps `recorded`, `stillPending`, `failed` and `message`. After the check, `released` gives the stored trades in `recorded` order and `stillWaiting` gives those in `stillPending` followed by those in `failed`. `failures` gives each failed trade's `reason` as a code beside its `message` (W-836); an answer to a trade gives the same of those behind it, and its own refusal has the code in `refusal.reason`. An answer that does not fit the trade has a reason of `PendingAnswerRefusal`, with `answerFirst` or `mostShares` where one applies (W-856); the rest of an opening not kept has an `OpeningRestRefusal`, with the shares found and stated (W-863). | `trade/controller/PendingTradeController.java` and `trade/service/PendingTradeRelease.java` |
| `GET /api/v1/me/portfolio/pending-trades`, `…/pending-trades/counts` | me | optional `search` (every word in the stock's code or name, the broker, buy or sell, or the day), `brokerName`, `accountHolderId`, and `from` with `to` on the trade date, both ends kept (W-912); the list also takes `status` and `reasonCode` → a page of `PendingTradeResponse`, each with its stock's `instrumentKind` (W-913), or the waiting trades of the same search counted by reason | `trade/controller/PendingTradeController.java`; `trade/service/PendingTradeSearch.java` |
| `GET /api/v1/me/portfolio/transactions/amendments` | me | optional `stockCode`, `brokerName`, `accountHolderId` of the trade corrected (W-916) → a page of `TradeAmendmentResponse`, newest first; each names its holder in `accountHolderName`, all read together (W-929) | `trade/controller/TradeAmendmentController.java` |
| `POST /api/v1/me/portfolio/movements` | me | `SecurityMovementRequest` → `SecurityMovementResponse` (201). After commit, openings, allotments, ESOP credits and gifts retry waiting sales only for the receiving holding. `released` lists the newly recorded trades and is empty on other responses. A refusal gives a code in `refusal.reason`, of `EntryRefusalReason` (W-842).. `accountHolderName`, and `counterpartyHolderName` for a gift between two holders, name the people (W-929) | `holding/controller/SecurityMovementController.java`; `holding/service/SecurityMovementService.java` (W-540h1) |
| `GET /api/v1/me/portfolio/holding-corrections` | me | optional `stockCode`, `brokerName`, `accountHolderId` (W-727), and `from` with `to`, the days it was made on in the app's time zone (W-919) → a page of `HoldingCorrectionResponse`, what each rebuild changed, newest first, with the stock's name and kind | `holding/controller/HoldingCorrectionController.java`; `holding/service/HoldingCorrectionService.java` |
| `GET /api/v1/me/portfolio/opening-suggestions` | me | → `OpeningSuggestion` for each holding whose sales wait for shares: the day and the fewest shares, or a `reasonCode` with `eventsBetween`, the company events in the way (W-918) | `holding/service/OpeningSuggestions.java` |
| `GET /api/v1/me/portfolio/movements` | me | optional `accountHolderId`, `brokerName`, `stockCode`, `reasonCode` → `List<SecurityMovementResponse>`, newest credit first; each names its holder in `accountHolderName`, all read together (W-929) | `SecurityMovementController.java`; `SecurityMovementService.java` (W-540h1) |
| `PUT /api/v1/me/portfolio/movements/{id}/cost` | me | `OpeningCostRequest` (`unitCost` or `totalCost`) → `SecurityMovementResponse`; an opening position's cost, stated or corrected afterwards; rebuilds the holding and its sales | `SecurityMovementController.java`; `SecurityMovementService.stateOpeningCost` (W-720) |
| `PUT /api/v1/me/portfolio/movements/{id}/relationship` | me | `GiftRelationshipRequest` (`relationship`: `SPOUSE`, `SONS_WIFE` or `OTHER`) → `SecurityMovementResponse`; what the receiver of a gift between two account holders was to the giver on that day, kept on both halves; marks the drafts of both whose years it changes | `SecurityMovementController.java`; `GiftRelationshipService.state` (W-968) |
| `POST /api/v1/me/portfolio/movements/{id}/void` | me | optional `reason`, kept with the time as `voidReason` and `voidedAt` (W-730) → `SecurityMovementResponse` with `voided: true`; rebuilds the holding; a gift between tracked holders is voided as a pair and both holdings rebuilt; refused while a later sale would not fit; voiding twice changes nothing | `SecurityMovementController.java`; `SecurityMovementService.java` (W-574, W-576) |
| `POST /api/v1/me/portfolio/movements/preview`, `…/movements/{id}/void/preview` | me | the same request → `EntryEffect`: the shares held and each year's realised gain that would differ, by account holder; each stock's name and kind and the holder's name are given (W-922); nothing is kept (W-731) | `SecurityMovementController.java`; `holding/service/EntryPreview.java` |
| `POST /api/v1/me/portfolio/custody-transfers` | me | `CustodyTransferRequest` (brokers, stock, quantity, `transferDate`, optional `sourceLotIds`, `dpCharge`, `notes`) → `CustodyTransferResponse` (201). After commit, only the destination holding retries waiting sales. `released` lists the newly recorded trades and is empty on other responses. A refusal gives a code in `refusal.reason`, of `EntryRefusalReason` (W-843). | `holding/controller/CustodyTransferController.java:32` – `:36`; `holding/service/CustodyTransferService.java:66` – `:91` (W-525a) |
| `GET /api/v1/me/portfolio/custody-transfers` | me | optional `accountHolderId`, `stockCode`, `includeVoided` (default `false`) → `List<CustodyTransferResponse>`, newest transfer date first; each names its holder in `accountHolderName`, all read together (W-929) | `CustodyTransferController.java:38` – `:44`; `CustodyTransferService.java:99` – `:111` (W-525a) |
| `DELETE /api/v1/me/portfolio/custody-transfers/{id}` | me | → `CustodyTransferResponse` with `voided: true`; refused once a moved destination lot was sold or acted on, or an action was performed at either broker after the transfer | `CustodyTransferController.java:46` – `:49`; `CustodyTransferService.java:113` – `:150` (W-525a) |
| `POST /api/v1/me/portfolio/custody-transfers/{id}/void` | me | optional `reason` → as `DELETE`, keeping why (W-730) | `CustodyTransferController.java`; `CustodyTransferService.java` |
| `POST /api/v1/me/portfolio/custody-transfers/preview`, `…/custody-transfers/{id}/void/preview` | me | the same request → `EntryEffect` (W-731) | `CustodyTransferController.java`; `EntryPreview.java` |

**More refusals with facts** (W-882, W-886), each as `refusal` beside its sentence: a sale's charges entered by code (`ChargesByCodeRefusal`: `reason`,
`side`, `chargeCode`, `enteredRupees`, `recordedRupees`); a corrected trade that is not the caller's, or whose quantity or price cannot be
(`EntryRefusal`); a waiting trade, group or event not on file, and corrections or accepted shares sent with an answer that takes none
(`PendingAnswerRefusal`); a day not set off (`SameDaySetOffRefusal`, or `EntryRefusal` when the holding cannot be worked out again).

**What no real trade holds** (W-952, W-954) is refused on a typed trade and an uploaded row alike, as `TradeRefusal` with the `field`: `AMOUNT_TOO_LARGE` past
1,000,000,000,000, `DATED_TOO_EARLY` before 1900-01-01, `TIME_ZONE_NOT_KNOWN`, and `TEXT_TOO_LONG` past 200 characters for an order number or 1,000 for a stock name
or comment. A `null` segment is delivery. An empty file is `FILE_EMPTY`, in `FileRefusal` and `SheetRefusal` (W-953).

**Selling more than is held, and four more** (W-887), as `TradeRefusal`: `NOT_ENOUGH_SHARES` with the `shortage` (`held`, `sold`, and the days no file
covers, `missingFrom` and `missingTo`); `COUNTED_IN_OPENING` with the `openingDate`; `RENAME_NOT_USABLE`. A stock with two ISINs on the day or another
maturity date on file is an `InstrumentRefusal` (`TWO_ISINS_ON_DAY`; `MATURITY_DIFFERS` with `maturityOnFile`). A waiting trade tried again answers these
codes in `failures`, where it answered `OTHER`; the sentence kept on it is unchanged. **A year's intraday profit without complete charges** (W-911) is an
`IntradayChargesRefusal`: `CHARGES_NOT_COMPLETE` with every such trade in `trades`, each with its `stockName` (W-930); the sentence names the first.

The admin routes carry `@PreAuthorize("hasRole('SUPER_USER')")` on top of the zone's rule (`HoldingsAdminController.java:27`, `:33`).

**Refusals (400 unless said)**, all in `PortfolioService.validateAssetRequest` unless named (`PortfolioService.java:189` – `:269`), so the JSON routes, every
upload row and an answered held trade all meet them:

| When | Message | Where |
|---|---|---|
| A body `email` other than the caller's | "Email does not match" | `:190` – `:193` |
| No stock code, broker, side or date | "A trade must name its stock code" / "… its broker" / "… whether it is a BUY or a SELL" / "… carry its transaction date; it is not taken to be today" | `:240` – `:253` |
| A security that is not on file, or a record of another type than its instrument's (W-650g); a deposit or policy goes on file with its first trade | "GHOSTCO is not on file; confirm the instrument at …"; "ACME is on file as EQUITY, so it cannot be recorded as MUTUAL_FUND" | `instrument/service/InstrumentService.java` (`requireType`) |
| A stock code a recorded rename retired, whatever the trade's date (W-356b) | "BARBEQUE was renamed UFBL (ex-date 2024-02-15); enter the trade under UFBL" (renames followed to the latest code); "The recorded renames of … form a loop (…); correct them before entering a trade"; "A recorded rename of … names no new code; correct it before entering a trade". The broker import checks every row first, so the file is refused before any row is recorded ("Row n: …") | `StockRenameService.java:103` |
| Quantity absent or ≤ 0; price absent or negative | "Quantity must be greater than zero, but was: …"; "Price is required; it may be 0 for a free allotment"; "Price must not be negative, but was: …" | `:197` – `:207` |
| A stock code with an outer space | "Stock code \"…\" has a leading or trailing space; …" | `:209` – `:214` |
| A date after today | "A trade cannot be dated in the future: …" | `:216` – `:222` |
| A `GOLD_BOND` with no maturity date, named or registered; a `LAND_OR_BUILDING` | "A GOLD_BOND needs its …; it is not assumed"; `AssetType.NOT_A_BROKER_TRADE` | `:224` – `:231` |
| No asset type; no exchange; an exchange its type does not list | "A trade must name its asset type"; "A trade of type … must name its exchange, one of …"; "Exchange \"…\" is not accepted for a trade of type …" | `:255` – `:269` |
| A sale with no lot, or more than is held on its date, of its segment (W-385b) | "Not enough DELIVERY holdings of INFY to sell: 5 held, 10 sold" (the sale's segment, held and sold) | `PortfolioService.java:630` – `:643` |
| An upload row the rules refuse | "Row n: …", a bad cell "Row n, …: …", n the spreadsheet's own number, its header being row 1 (W-859); no row is logged (W-860). Each value is read under the heading of its own column; a value under an empty heading is refused, and a column headed by a word or number we do not know is not read (W-868) | `importing/dto/SheetRefusal.java`; `importing/service/parser/AssetRequestParser.java` |
| A date range missing a bound (`/stocks/search`) | "A date range is required: dateRange with startDate and endDate"; `refusal` names the day missing (`FilterRefusal`, W-910) | `PortfolioQueryService.java:90` – `:92` |
| `/stocks/{stockCode}` for a stock with no lot | "Stock not found", with `refusal.reason` `STOCK_NOT_HELD` (`HoldingRefusal`, W-901) | `PortfolioQueryService.java:50` – `:52` |
| A P&L year not written as stored (`2025-26`) | the form `2025-2026` named (`FinancialYear.parse`) | `ProfitAndLossService.java:243` |
| A V2 sale whose rows do not match its lots; a sale neither side of which records an asset type | "The sale of … has n trade-outcome rows for m lots"; "Neither the sale of … nor the lot it was sold from records an asset type, …" | `ProfitAndLossService.java:366` – `:369`, `:442` – `:446` |
| XIRR with one stock priced twice | "Field 'currentPrices' names … more than once; give one price per stock", with `refusal.fields` (W-955) | `AnalyticsService.java:243` – `:247` |
| Export with no entity, an unknown one, an unknown column, or `queryFilters` on `holding-entries` | "Name the entity to export: one of assets, transactions, holding-entries, transactions-template"; "Invalid entity name: …"; "Cannot export …"; "holding-entries is exported whole: …"; `refusal` (`ExportRefusal`, W-902): `reason` `LIST_MISSING`, `LIST_NOT_KNOWN`, `COLUMN_NOT_KNOWN` or `FILTERS_NOT_TAKEN`, the names `unknown` and those `accepted` | `EntityExportService.java:48` – `:63` |
| A property sale: no name; no dates, or sold on or before bought; a price ≤ 0; bought (`acquisitionMode` `PURCHASE` or left out) with a cost ≤ 0 or a previous owner; received (`GIFT`, `WILL`, `INHERITANCE`, and `PARTITION`, `LIQUIDATION`, `DISSOLUTION`, W-453c) with a cost or acquisition expense of the seller's own, no previous owner, a previous owner with no date, a cost or value ≤ 0 or no improvements list, both a cost and a value or neither (W-453a), dated after the receipt, or an improvement of theirs outside their ownership (W-226); any other mode; no stamp duty value, or ≤ 0 (W-088g6); an expense code not a `PropertyExpense`, or negative; an improvement with no date, a cost ≤ 0, or dated before the purchase or after the sale (W-088g7); a valuation with no date, a fair market value ≤ 0, or a stamp-duty value given and ≤ 0 (W-088g8); an agreement with no date, a value ≤ 0 or no payments list, dated after the sale, a payment with no date, an amount ≤ 0 or no mode, dated after the sale, or payments adding up to more than the price (W-088g6b); an amount taxed on receipt ≤ 0 (W-453b); posted twice | "A property sale needs the property's name", …, "A property bought needs its cost above nil", "A property bought has no previous owner to enter; …", "A property received by … has no cost or acquisition expense of your own: …", "A property received by … needs its previous owner: …", "A previous owner needs the date they acquired the property, …", "A previous owner needs either what the property cost them or, …", "The previous owner acquired the property before you received it on …", "A property is acquired by PURCHASE, GIFT, WILL, INHERITANCE, PARTITION, LIQUIDATION or DISSOLUTION, not …", "A property sale needs its stamp duty value above nil: …", "The expense … is not one of …", "An improvement needs the date it was made and a cost above nil", "An improvement is made while the property is owned, …", "A valuation needs the date it is for, a fair market value above nil and, where one is given, a stamp-duty value above nil", "An agreement needs its date, …", "An agreement fixing the price comes on or before the sale, …", "A payment needs the date it was made, an amount above nil and its mode", "A payment towards the price is made by the sale on …", "The payments towards the price add up to more than the sale price", "The amount taxed as your income when you received the property must be above nil; …", "The sale of … is already recorded" | `PropertySaleService.java:103` – `:268` |
| A sale's charges by code: not adding up to those recorded, a code not in the catalogue, a sale the charge engine priced, or STT left out with no exchange recorded (W-644) | "The … charges entered add up to ₹… and those recorded without a breakdown to ₹…; they must be equal", … | `trade/service/ChargesByCodeEntry.java` |
| Every attempt collided with another trade | 409 "Another trade was being recorded at the same moment; this one was not recorded — send it again" | `trade/service/TradeCollisionRetry.java:47` – `:48`, `:80` – `:96` |

Every stock, fund and bond on file has a kind (W-782); only a deposit or a policy has none. A company share, exchange-traded fund, REIT and InvIT all trade as `EQUITY`. A change to the register appears on the next read, including for historical trades. Allocation percentages use known invested cost. The holding entry filter `kind` selects trades, movements or transfers independently of `instrumentKind`.

XIRR coverage counts each stock code once, across the selected holders. A recorded cash flow or a priced open holding counts toward `includedStocks`. Each omitted code contributes once to `excludedStocks` and appears under the first applicable reason in this order – `incompleteHistory`, `cashNotRecorded`, `missingPrice`, `noCashFlow`. Coverage is available even when `converged` is false.

## 4. Stored data

PostgreSQL tables (W-337e, D-949; Flyway `db/migration/portfolio/V9__portfolio.sql`). Primary keys are caller-assigned `VARCHAR(255)`
with `@PrePersist` random-UUID default — not time-ordered the way a Mongo `ObjectId` was (see gaps 1 and 3). Nested, never-queried-into
structures (`order_time_quantities`, `corporate_actions`, `realised_profits`, request/charge maps) are
`TEXT` JSON columns via `AttributeConverter`s (`shared/entity/JsonColumnConverter.java`; `CorporateActionListConverter`,
`OrderTimeQuantityListConverter`, `RealisedProfitsConverter`, `StringListConverter`, `StringDoubleMapConverter`, `AssetRequestConverter`).
A converter's `empty()` is the value for a blank column: `List.of()`/`Map.of()` for a collection column, but `null` for
`RealisedProfitsConverter` — a null `realised_profits` means the row was never folded into, which
`ProfitAndLossService` already tells apart from a zero `RealisedProfits` (`RealisedProfitsConverter.java:25` – `:31`).

**`assets`** (`holding/entity/AssetEntity.java:45` – `:187`), one lot:
- **Who and what:** `email` (encrypted, searchable), `account_holder_id` (the holder in `account_holders`), `stock_code`, `stock_name`,
  `exchange_name`, `broker_name`, `asset_type`, `segment` (`DELIVERY` when absent).
- **The lot:** `transaction_date`, `price`, `quantity`, `broker_charges`, `misc_charges`, and how much of each earlier sales have taken,
  `allocated_buy_charges` and `allocated_buy_misc_charges`.
- **Its history:** `buy_transaction_ids`, `sell_transaction_ids` (`StringListConverter`), `corporate_action_type` (the action that created
  it, e.g. a bonus), `corporate_actions_json` (the actions applied to it, `CorporateActionListConverter`), `order_id`,
  `order_time_quantities_json` (each execution's time; the lot's own `order_execution_time` was never written and V24 drops it, W-214) (`OrderTimeQuantityListConverter`), `timezone_id`, `comment`,
  `audit_metadata`, `version` (optimistic locking, added at the port).
- `OrderTimeQuantity` compares by value (`@EqualsAndHashCode`, W-337e), needed for Hibernate's converter dirty-check: without it, a lot
  with a non-empty `order_time_quantities` is rewritten — audit trail and all — on any flush that merely loaded it, since a freshly
  deserialized list is never `.equals()` to the one it was loaded from.
- No index is declared on it; the "oldest lot of a day" finder orders by `audit_metadata.created_at`, not id (W-337e, D-949;
  `holding/repository/PortfolioRepository.java`), since the id carries no time order here.

**`transactions`** (`trade/entity/TransactionEntity.java`) stores one row per recorded trade.
- The same trade facts as a lot, plus `total_value`, `transaction_type`, `comment` and `order_execution_time`.
- **De-duplication** uses `idempotency_key` (unique, sparse), `trade_fingerprint` (indexed, not unique) and `submitted_at`.
- On older trades, `source_temp_transaction_id` (unique, sparse) links a redriven trade to the held one it came from.
- `asset_request_json` stores the original request through `AssetRequestConverter`.
  `trade_flow` identifies the flow that recorded the trade (`V2` since W-416c, `V1` or none on older rows).
- Indexes are declared on the Flyway migration itself, not created at start: `PortfolioIndexInitializer`, which used to build them on
  startup and carry on when one could not, is gone (W-337e) — a migration either lands cleanly or fails the deploy.

**`profit_and_loss`** (`profitloss/entity/ProfitAndLossEntity.java`), one user's financial year:
- `email` (encrypted, searchable), `account_holder_id` (the holder whose trades it folds, never null since V42, W-507) and
  `financial_year` (`2025-2026`), unique together on `pnl_user_year_idx`.
- **`version`**: optimistic locking, because every trade reads, changes and writes the whole row. Under MongoDB this was pre-empted in
  practice by the database's own write-conflict detection on the replica set; under PostgreSQL there is no document-level equivalent, so
  `version` is now the only place two concurrent trades for the same user and year are caught (`TradeCollisionRetry` retries on it).
- **`realised_profits_json`**, a `RealisedProfits` (nullable — see above) holding two hierarchies:
  - **Capital gains**, `gains_by_asset_and_segment`: per asset type and segment a `FinancialReport` → `capital_gains` per month
    (`MonthlyReport`) → `first_half_report` (days 1 – 15) and `second_half_report`. Every level carries `purchase_amount`, `sell_amount`,
    `profit`, `misc_charges` and `brokerage` (`profitloss/entity/model/ReportModel.java`; `FinancialReport.java`; `MonthlyReport.java`).
  - **Charges**, `yearly_charge_summary` → months → halves, each `amount_by_code` and `total_charges` (`portfolio.charges`'
    `ChargeSummaryReport`).

**`trade_outcomes`** (`trade/entity/TradeOutcomeEntity.java`), one row per lot a sale consumed, or one per property sale:
- **Who and what:** `email` (encrypted), `account_holder_id`, `stock_code`, `stock_name`, `exchange_name`, `broker_name`,
  `asset_type`, `segment`, `instrument_sub_class` (null until an instrument registry exists).
- **The buy side:** `original_buy_price`, `ca_adjusted_buy_price`, `buy_quantity`, `buy_date`, `buy_broker_charges`, `buy_misc_charges`,
  and `buy_charge_breakup` by charge code.
- **The sell side:** `sell_price`, `sell_quantity`, `sell_date`, the same charges, and `sell_charge_breakup`.
- **Figures:** `total_buy_value`, `total_sell_value`, `net_profit`, `profit_percentage`, `holding_period_days`, `financial_year`.
- **Lineage:** `source_sell_transaction_id`, `source_buy_lot_id`, `is_ca_derived`, `applied_corporate_actions`, `acquisition_mode`,
  `acquisition_corporate_action`, `disposal_corporate_action` (the sale action, such as `BUYBACK`, carried separately from acquisition), `buy_exchange_name`, `buy_segment`, `sell_exchange_name`, `sell_segment`, `audit_metadata`.
- **Indexes:** `{email, sell_date}` and `{email, source_buy_lot_id}`, declared on the migration.

**`instrument_aliases`** (`instrument/entity/InstrumentAliasEntity.java`; Flyway `V15__instrument_aliases.sql`, W-440b): `kind` (`ISIN`, `SCRIP_CODE`,
`BROKER_SYMBOL`), `broker_name` (null for an ISIN), `value` as a broker's file writes it, and the `stock_code` it names; unique on kind,
broker and value. Written only by the owner; no user's data.

**`broker_import_starts`** (`importing/entity/BrokerImportStartEntity.java`; Flyway `V16__broker_import_starts.sql`, W-440c1): `email`, `broker_name`,
`account_holder`, `starts_on`; unique on the first three. Personal data (a holder's name), erased with the account.

**`assets.available_from`** (`holding/entity/AssetEntity.java`; Flyway `V62__asset_available_from.sql`, W-574): the nullable date a lot became available for sale when it arrived after its acquisition date (a movement's credit date, a custody transfer's transfer date); null means the lot's own date. The sale query filters on `coalesce(available_from, transaction_date)`. V62 fills existing IPO, ESOP, gift and family-transfer movement lots from their movement's date.

**`security_movements`** (`holding/entity/SecurityMovementEntity.java`; Flyway `V56__security_movements.sql`, W-540h1), one entry of a holding
that is not a trade: `email`, `account_holder_id`, `broker_name`, `asset_type`, `stock_code`, `stock_name`, `isin`, `direction`
(`CREDIT`/`DEBIT`), `reason_code` (`MovementReasonCode`), `quantity`, `movement_date` (the depository's credit date, R-1),
`allotment_or_transfer_date` (nullable, V57), `previous_owner_acquisition_date` and `counterparty_holder_id` (nullable, V61, W-526),
`unit_cost`, `total_cost`, `charges`, `notes` and `voided` (a voided movement is not replayed), with `audit_metadata`. Indexed on
`email` and `(email, stock_code)`. Personal data, erased with the account.

**`custody_transfers`** and **`custody_transfer_lots`** (`holding/entity/CustodyTransferEntity.java:34`, `holding/entity/CustodyTransferLotEntity.java:29`; Flyway
`V60__custody_transfers.sql`, W-525a), an own-account move of a security between two brokers of one holder. The transfer row carries
`email`, `account_holder_id`, `from_broker`, `to_broker`, `asset_type`, `stock_code`, `stock_name`, `isin`, `quantity`, `transfer_date`,
`dp_charge` (a fact, default 0), `notes`, `voided` and audit columns, indexed on `(email, account_holder_id, stock_code, voided)`. Each
child row links one `source_lot_id` to one `destination_lot_id` with `moved_quantity`, `original_acquisition_date`, `unit_cost`,
`allocated_broker_charges`, `allocated_misc_charges`, `buy_charge_breakup_json`, `acquisition_mode` and `corporate_actions_json`;
`source_lot_id` is the lot's first buy id, and V64's `source_available_from`, `source_allocated_buy_charges` and
`source_allocated_buy_misc_charges` let an undo give back the same lot (W-575);
`deleteByEmail` erases the user's transfers with the account (`UserRecordsErasureService.java:70`).

## 5. Behaviour

**Recording a trade** (`TransactionService.java:59` – `:105`). Before a trade changes a lot it is recognised as a repeat, in this order:
1. **An `idempotencyKey`** this user already used: the earlier trade, unchanged.
2. **The same fingerprint** within `app.portfolio.idempotency.window-seconds` (60). The fingerprint is a SHA-256 of email, stock, broker,
   holder, asset type, side, quantity, price and date (`trade/service/TradeFingerprint.java:26` – `:38`).

A repeat answers "Transaction already recorded; this submission was a repeat and changed nothing" (`PortfolioService.java:61` – `:62`).
An upload row has the key `upload-trade:{TradeFingerprint.ofRow}:{its occurrence among equal rows of the file}` (W-440a), and a
broker-import row `broker-trade:` with the same parts (W-440e1, D-1064), so a file sent again, or a later one overlapping it, records
each trade once, while two equal rows in one file are two trades; the prefix tells an imported row from one entered by hand.

**How shares came is read from one place** (W-540q11). `HoldingLedger` joins `transactions`, `security_movements` and
`custody_transfers` into `HoldingEntry`, a sealed kind; XIRR, the summary, the reconciliation, the opening suggestions, the history
routes and the export read it. An entry's cash is a sum, none, or not recorded: an ESOP, a gift, a family transfer and an opening are
not recorded, so XIRR leaves their stock out and names it. `ArchitectureTest.only_listed_classes_read_trades_alone` lists the classes
that may read `TransactionRepository` instead, each with its reason. The database applies the caller's filter
(`HoldingEntrySearch`), and a page reads only the rows it can reach and the charges of its own trades (W-956).

**A security movement is not a trade** (W-540h1). `POST /api/v1/me/portfolio/movements` records a `CREDIT` — an `IPO_CREDIT` (a
positive quantity, the credit date R-1 and a unit or total cost) or an `ESOP_CREDIT` (the fair market value on exercise as its unit
cost, the credit date and the allotment or transfer date) — with the depository reason code and the ISIN the lot needs (W-524). The holding key is rebuilt in the
same transaction: on one date the replay takes credits (movements and incoming transfers), then trades in their own order, then
debits and outward transfers (W-574), makes a lot dated the credit date for IPO or the allotment/transfer date for ESOP and priced at
its stated cost, with `available_from` set from the credit date; it is available for sale only from that date (the sale query reads
`coalesce(available_from, transaction_date)`). Live sales and replay stamp `IPO` or `ESOP` on the sale rows. An ESOP without the
allotment or transfer date, or with one after the credit date, is refused. Recording under a stock code a recorded rename retired is
refused by `requireCurrentCode`; an exact repeat (holder, broker, stock, reason, date, quantity, cost) is refused naming the stored
one; a movement dated before an action already performed names that action in the ledger through the late-trade path before its
rebuild. `POST /api/v1/me/portfolio/movements/{id}/void` voids a caller's own movement (`voided` now written) and rebuilds its holding;
it is refused when a later sale would no longer fit, and voiding twice changes nothing. `OWN_ACCOUNT_TRANSFER` is refused and points to
`POST /api/v1/me/portfolio/custody-transfers`. A movement alone makes its key, so a credit dated before a sale already recorded is
taken by that sale on the next rebuild. A recorded buyback sale is replayed as a sale, while a corporate-action acquisition credit is
replayed through its action. The rebuild still refuses V1 or flowless sales and unrecorded lot-changing actions (W-540n2a0).
Renames, folds and holder merges move `security_movements` and `custody_transfers` with their lots; a fold's answer counts both.
`POST /api/v1/me/portfolio/account-holders/{id}/merge/preview` and `POST …/account-holders/{holderId}/brokers/{broker}/reset/preview`
(`HolderChangePreview`, W-745, W-746) run the merge or the reset and undo it: the counts by table, or the refusal in the same words. A reset refused
gives a `BrokerResetRefusal`: `NAME_DOES_NOT_MATCH`, or `TRANSFER_IN_THE_WAY` with the transfer (W-827). A merge
moves every table that names a holder (W-750): a `profit_and_loss` year only the merged holder has moves as it is, and one both have is folded again
from both holders' sales and charges (`HolderYearRefold`, which a reset uses too). A tax draft of either holder is marked out of date where the other
sold, gave away or day-traded in its year (`DraftHoldingsChangedListener.holdersMerged`, W-751).
`asset_type` is never null, `kind` only for a deposit or a policy, and `fund_underlying` says what a fund or an exchange-traded fund holds (V84,
W-782, W-784): the proposals fill it where NSE's or AMFI's words settle it (`instrument/service/parser/ListedUnderlying.java`), else the owner
states it. Every other kind says it by itself (`InstrumentKind.underlying`).
Trades, lots, sales, movements and transfers link to `instruments` on code and type together, fund figures and values on code (V79, W-650g),
and a rename or fold moves every table the database links there (`instrument/repository/InstrumentLinks.java`), so a new one needs no code; it is refused
where both codes have a fund's figures for one year or a value for one day.

**A gift or family transfer is a movement** (W-526). `GIFT` (code 92) and `FAMILY_TRANSFER` (code 89) are accepted reasons.
An external giver's `CREDIT` requires the previous owner's `unitCost` or `totalCost` and `previousOwnerAcquisitionDate` (not after the
movement date), stores the credit with those facts and rebuilds the receiver's key (`SecurityMovementService.java:98` – `:144`). A
tracked giver's `DEBIT` names the receiver in `counterpartyHolderId` (or a `CREDIT` names the giver there): both holding keys are locked
in reading order, the same-holder move is refused pointing to custody transfers, the giver's `DELIVERY` lots are selected FIFO,
refusing a short holding, a gift date before the selected lot's acquisition date, or any `ESOP` lot under the proviso to 1961
s.47(iii); the giver's lots are reduced without a sale row or P&amp;L row and paired with the receiver's `CREDIT` rows carrying the
prior owner's acquisition date and cost (`SecurityMovementService.java:147` – `:275`). Replay makes the gift lot dated the previous
owner's acquisition date but `availableFrom` the gift date, maps `GIFT`/`FAMILY_TRANSFER` to `AcquisitionMode.GIFT` on later sales and
replays the giver's `DEBIT` from the lots its credits name. Each credit carries its share of the lot's remaining charges and breakdown,
the giver's lot and its debit (V63), and both holders are rebuilt with the gift; a due, unperformed action refuses it (W-576). Live sales stamp `GIFT`
and the prior owner's date too (`TradeOutcomeRecorder.java:75` – `:101`). Required refusal of an ESOP lot names 1961 s.47(iii)
(`SecurityMovementService.java:220` – `:222`).

**Dates, reasons and refusals of an entry** (W-719, W-730, W-732): a movement, a custody transfer or a property sale dated after today is
refused, as a trade is. A voided movement or transfer keeps when and, if its owner said, why; one voided before V82 has neither, and an opening the
app itself replaced has the time alone. A refusal carries `refusal`, the same facts a refused correction gives (`EntryRefusal`): fewer shares
than asked, a company event performed since, or the sales left short. **Answering a waiting trade** names the trades it let through and those
still waiting (W-733).

**A custody transfer is not a trade** (W-525a, W-525b). `POST /api/v1/me/portfolio/custody-transfers` moves a security between two
brokers of the same holder: it validates two different security brokers, positive quantity, transfer date, non-negative DP charge,
security asset type and stock code, locks both holding keys in broker-name order and refuses when a blocking corporate action is due on
or before the transfer date (`CustodyTransferService.java:156` – `:200`), selects open `DELIVERY` source lots FIFO or in the named
`sourceLotIds` order, refuses a lot acquired after the transfer date or too small a holding, reduces each source lot and opens a linked
destination lot preserving acquisition date, price, pro-rata remaining broker/misc charges and `buyChargeBreakup`, acquisition mode
and `corporateActions` copies; the received lot names itself as its only buy id, and the link names the source lot (W-575). `DELETE` marks the transfer voided and
restores the source quantity and charges (recreating a source lot deleted by a full move) only while every destination lot still holds
the moved quantity, has no sale and the same corporate-action count (`CustodyTransferService.java:113` – `:150`, `:413` – `:473`).
`HoldingReplay` loads non-voided transfers for a key: outward transfers debit source lots on `transferDate` and inward transfers credit
destination lots with their original acquisition date but `availableFrom` the transfer date, so a sale before the credit is refused; a
sale dated before a future outward transfer reserves its quantity and charges, refusing a sale that would break the move. The
sale's charge is its share of the whole lot, as live, and never more than is unreserved. A gift or transfer the replay cannot take from
its lots answers `REFUSED_MOVED_LOTS`, which also refuses a late trade; any other refusal lets a late trade stand (W-575, W-576). `HoldingRebuildDryRun` adds both broker keys and their custody entries so dry
runs match rebuilds (`HoldingRebuildDryRun.java:243` – `:252`, `:450` – `:470`).

**Held trades** (W-440e1, W-440e2; D-1063 C16 C17, D-1064, D-1065; `HeldTradeService`, `PendingTradeRelease`, table `pending_trades`).
Whichever of a trade entered by hand and its imported copy comes second is held. A trade entered by hand (V2 or a template upload
row) resembling an imported one by the rule below is held after its own checks, kept with the flow that received it and recorded
through V2 when answered, one held as V1 before W-416c too; in an upload, the later rows of its stock wait behind it in the sheet's order. An import row
with the same broker, holder, stock, side, date and quantity as a trade entered by hand (V2 or the template upload — not a
corporate action's row, not an imported one), its price within 0.05, is held instead of recorded; every later row of that stock in
the file waits behind it. Other stocks can still be imported or uploaded. A name change renames pending rows too.
At `POST /api/v1/me/portfolio/pending-trades/{id}/resolution`,
`SAME_TRADE` keeps the key without recording another trade. `RECORD` records it. Waiting rows are then released in execution order
until one resembles a trade entered by hand or V2 refuses one, which is held in its turn. A recorded row
gets status `RECORDED`. While any is held or waiting (W-440e3, D-1066), the holding lists answer header `X-Held-Trades` (the count, 0 when
none), P&L field `heldTrades`, and `tax.planning`'s capital-gains read (`CapitalGainsAdapter`) and held-lots view refuse.
The key an upload row had before W-440a (`upload:{digest of user, quarter and file}:{row}`) is no longer looked up: no database held one
(D-1062).

**A broker import** (W-440c1, W-440c2; D-1058, D-1059) reads a Zerodha tradebook (`ZerodhaTradebook`), a Fyers tradebook CSV (`FyersTradebook`, its exchange named by
`exchangeName`, D-1061) or an Upstox trade statement
(`UpstoxTradebook`: equity layout C, fund layouts A and B — a fund's money is its `Amount`, `BMF` recorded as `BSE`, D-1060) strictly, through `TradebookSheet`: one sheet, the layout's header wherever it sits, every cell as the
samples write it; any failing row refuses the file. Each instrument (Zerodha's ISIN, Upstox's scrip code for UPSTOX) must be in
`instrument_aliases` (W-440b), each row on
or after the user's start for that broker and holder (`broker_import_starts`, C8a). A row before a split, bonus, demerger or conversion already
performed meets V2's rule for it, as on every route (below; C13a's import-only refusal went with W-540d3c). Rows then go through V2 in execution order, each a trade of its own; a row V2 refuses stops the import, saying how
many were recorded before it. `TenderPairOrder` keeps that order except that a sale inside a stored `BUYBACK` window
(`InsideTenderWindow.windowCovers`) is emitted immediately before its equal opposite same-day buy from the same file — same stock,
broker, holder, quantity and price within `DoubleUtil`'s tolerance (`W-583`) — whichever row the file lists first; the sale pends
`INSIDE_TENDER_WINDOW` and the buy joins its group as `OFFSETTING_PAIR`. Unmatched rows and rows outside a window stay in execution
order.
`SameDaySetOff` (W-616, D-1549) then sets each day's buys of a share off against its sales on one exchange, earliest rows first: the
matched quantity is recorded `INTRADAY`, whatever product the file names, and only the rest is a delivery. A row partly matched becomes two
trades; the delivered part keeps the row's key and the intraday part's is that key plus `:intraday`, so the file sent again records nothing
twice. The day's intraday buys are recorded before its sales. A day is left as the file has it, and the answer says so, when part of it was
imported before or was entered by hand; a day inside a buyback's window, or with a buy and a sale equal in quantity and price, is left to the
returned-tender checks.
**Setting off a day already recorded** (W-641, D-1616; `POST /api/v1/me/portfolio/transactions/same-day-set-offs`, and the admin's under
`/users/{email}`): `RecordedDaySetOff` does the same for one share, broker, holder, exchange and day the owner names, since no recorded field
says whether the share was in the trade-for-trade segment. The matched trades become `INTRADAY`, a partly matched one is split as above with
the recorded row keeping its id, the day's deliveries are priced again (the depository charge moves to a sale still delivered), the key is
rebuilt and each changed trade gets a `SAME_DAY_SET_OFF` row in `trade_amendments`. It refuses, changing nothing, where a buyback was open, an
entry of the day came from a company event, or the rebuild refuses the holding, as it does one with a trade recorded before the flow was kept.
A second run finds nothing to set off.
**Entering an old sale's charges by code** (W-644, D-1618; `POST /api/v1/me/portfolio/transactions/{id}/charges-by-code`, and the admin's under
`/users/{email}`): `ChargesByCodeEntry` breaks down what a sale of the first flow recorded as one total, for its lots' purchases and for itself.
Each side must add up to the total recorded, so nothing else changes; each code is shared over the sale's lots by their charge. STT left out is a
line at nil. The entry is a `CHARGES_BY_CODE` row in `trade_amendments` and publishes `HoldingCorrected`; a second entry replaces the first. A sale
the charge engine priced is refused, since a rebuild would drop the entry.
**What a waiting trade says** (W-737, W-738): a sale found short of shares gives `heldQuantity`, the shares held that day, and, where a gap in
the files explains it, `missingFrom` and `missingTo`; a trade waiting for another reason has none of the three, nor has a sale held before V83
until it is checked again. `GET /api/v1/me/portfolio/pending-trades/counts` gives each reason's `valueRupees`, quantity times price of its
trades, bought and sold alike, before charges. The list at `GET /api/v1/me/portfolio/pending-trades` takes several values of `status`: waiting
trades alone come in trade order, and with any other status the latest answer comes first (W-835).

**What a correction answers** (W-714 to W-718): a new date after today is refused, as for a new trade. The answer, and each row of
`GET …/transactions/amendments`, names the trade and gives the fields before and after one by one; making a correction also answers its
`effect`, the shares held, with each stock's name and kind (W-922), and each year's realised gain before and after. `POST …/transactions/{id}/amendments/preview` runs the same
correction and rolls it back (`TradeAmendmentPreview`), so it cannot say something else than the correction does. A refusal is a problem with a
`refusal` member beside its sentence: a `reason` (`EntryRefusalReason`) and the `shortSales`, each with the stock's name on file (W-927) and the shares held and sold that day.
A refused property sale gives a `reason` too (`PropertySaleRefusalReason`, W-841); one dated after today gives `DATED_IN_THE_FUTURE`, as every entry does.
**Correcting an intraday trade** (W-624, D-1572; `POST /api/v1/me/portfolio/transactions/{id}/amendments`): the holding's rebuild passes an
intraday trade by, so `IntradayTradeCorrection` prices an amended one again, deletes the `user_charges` row of a voided one, folds the charge
summary of the years it was and is in from the rows left, and publishes `HoldingCorrected` for them, which marks their tax drafts.
**Correcting a delivery trade** (W-618, D-1573): `DeliveryTradeCorrection` runs before the rebuild, which reads the recorded charges. It prices
again the corrected trade, the live sales of a day a corrected sale left or joined (the depository charge is levied once a share a day), and a
scheme's sales from that day on (their exit load rests on the lots taken and on the free units earlier sales left, W-303b), drops a voided trade's charge row, and folds the summary of every year touched. A trade
with no recorded charge keeps the one entered (ADR-32). `LateTradeRebuild` runs the same step for a trade recorded late (W-625, D-1577): a scheme's
sales from its day on are priced again before the key is rebuilt.
**A rebuild marks the tax drafts** (W-619, D-1576): `HoldingCorrected` names every year with a sale whose facts the rebuild changed, its dates or
charges as much as its gain, since a corrected buy date can change the term and leave the profit. Unsold lots alone name no year.
A fund sale from a file that rounds units (Upstox B, 2 decimals) written above what its n lots hold by
no more than (n + 1) × 0.005 sells every unit held, its money unchanged (D-1060).

**A Zerodha IPO row is an IPO credit** (W-540l2): a blank-ISIN row whose Trade ID and Order ID are both `IPO`, in the same 13-column header, is read as a `BrokerCredit` and recorded through `SecurityMovementService.record` before the file's trades, so a sale in the same file finds its shares. The caller states each row's depository credit date as repeatable `ipoCreditDate=SYMBOL:yyyy-MM-dd`; a missing or unmatched value refuses the file before anything is recorded. The instrument is the file's symbol as `BROKER_SYMBOL` for `ZERODHA`, and its ISIN comes from the registry for the credit date. The movement's unit cost is the file's price with zero charges, and its notes carry the file's own Trade Date. The k-th equal credit in a file (holder, broker, stock, quantity, unit cost) counts as already recorded when the holder has at least k such live IPO credits, whoever entered them; a stored IPO credit of the stock that no file row matches, or a hand-entered BUY of the same stock and quantity within ₹0.05 of the price, refuses the file naming the stored row. The answer counts credits apart from trades (`N IPO credit recorded, M already recorded`). The check and the write share the holding's lock.

Rights credits, separate entitlement lapses, partly paid calls and bond face-value reductions are replayed as dated corporate actions
(W-540i2). A call adds to the unit cost; a lapse closes the remaining entitlement, and a bond reduction records the action without closing the lot.

**A corporate action is never waited for** (W-540d3c, D-1342). `TradeCorporateActions.dueActions` finds actions due by the trade date for this stock, user and broker. V2 performs them in ex-date order (record date when absent), then priority, through
the `CorporateActionsDue` event (`portfolio.event`'s `DueCorporateActions`); the answer ends "; applied first: TYPE record-date, …". An action
that cannot be performed (a bonus with no allotment date) refuses the trade with its own reason. A trade dated **before** an action
already performed (`performedActionsAfter`) has `LateTradeRebuild` name its holder in the applied-action ledger and rebuild its key so the
action reaches it. A key the rebuild refuses (a V1-era trade on it) refuses the trade naming the action, "… would miss it", with an
`EntryRefusal`: the `reason` it could not be rebuilt and, in `events`, each action already applied with its `type` and `recordDate` (W-897); a
gift or credit refused for the same cause gives them too. In an answer that lists several trades the code is `HOLDING_NOT_REBUILT`;
for a trade that two rate cards or charge profiles would both price it is `RATE_CARDS_OVERLAP` (W-904).

`AppliedCorporateActionRepository.appliedAmong` identifies performed actions by action id, user and broker.

**The flow** (`PortfolioService.java:74` – `:134`, V2; W-416c removed V1, D-1193).
- **A buy** is always a lot of its own (`:425` – `:441`).
- **A buy's charges** are priced before the lot is written; when the engine has a figure, the computed total is the lot's cost (`:425` – `:457`).
- **A sale** takes lots of its stock, broker, holder and **segment** (W-385b), oldest first, one date's in the order made; the matched lots go to the trade-outcome recorder and the P&L (`:468` – `:541`).

**A sale's lots** are those of the stock, broker and holder dated on or before the sale, sorted by date (`PortfolioRepository.java:26` –
`:30`; see gaps 2 and 3). A lot is taken whole when the sale needs at least all of it, within `DoubleUtil`'s tolerance. A lot left with
nothing is deleted (`PortfolioService.java:526` – `:535`, `:795` – `:810`).

**A buy charge taken once** (`trade/service/LotChargeAllocator.java:36` – `:72`): each sale takes `round(paid − already taken) × sold ÷ held
before this sale`, to paise, and records it on the lot. So the last sale takes exactly what is left.

**Collisions** (`TradeCollisionRetry.java`). Every trade rewrites the user's one `profit_and_loss` row for the year. Under PostgreSQL
(W-337e, D-949 C5a) a collision surfaces as one of three things, none of them Mongo's `TransientTransactionError`: an
`OptimisticLockingFailureException` from `ProfitAndLossEntity` or `AssetEntity`'s own `@Version` check; a lock timeout or deadlock
(`CannotAcquireLockException`, Postgres `40P01`); or two attempts both creating the user's first `profit_and_loss` row for the year at
once, a `DataIntegrityViolationException` on `pnl_user_year_idx`. The trade is then run again from a fresh copy of its request: up to 5
more times, waiting 20 ms and doubling to at most 500 ms, with 10 ms of jitter.

**The views** (`PortfolioQueryService.java:62` – `:179`). A holding is the lots of one stock, broker and account holder with something
left:
- **Quantity** is their sum, and **price** the value-weighted average of their prices.
- **Charges** are summed.
- **`transactionQuantities`** gives the quantity per buy date, and **`daysHeld`** the days from each buy date to today.

**Erasure** (`UserRecordsErasureService.erase`) clears these records in one transaction, rolling back on failure.
- Lots, trade outcomes, transactions and P&L
- Applied corporate actions, holding corrections, trade amendments, security movements and custody transfers
- User charges and charge accounts
- Broker import starts, covered periods, pending trades and account holders

Account erasure calls the same service through `PortfolioRecordErasure`.

**A V2 sale's outcome rows** (`trade/service/TradeOutcomeRecorder.java:60` – `:177`), one per matched lot:
- **The sale's charges** are split across the lots by quantity, per charge code. Each lot takes the running total up to it, less
  what earlier lots took, so the parts sum exactly to the sale's charge (`:105` – `:123`). With no engine figure, the entered
  `brokerCharges` is split the same way, outside the breakdown (`:72` – `:75`).
- **The lot's buy charge** is taken once (`LotChargeAllocator`, `:166` – `:167`). The buy charges by code come from the engine's row for
  the lot's first buy; a sale takes its share of what is left of each code after the lot's earlier sales, read from their rows
  (`TradeOutcomeService.buyChargesTakenFrom`), as the rupee total does (`:129` – `:130`, `:246` – `:261`; W-386a).
- **Figures:** total buy = price × quantity + buy charges; total sell = sale price × quantity − sell charges; net = sell − buy; each
  to paise (`:162` – `:177`).


**The P&L** (`ProfitAndLossService.java:95` – `:378`):
- **A V2 sale** folds its outcome rows into its sale date's year, under the sale's asset type (else the lot's) and segment (delivery
  when absent). Each row adds its cost, sale value, net profit, brokerage and misc to the year, the month and the half
  (`:139` – `:299`).
- **A trade's computed charges**, buy or sale, fold into the charge hierarchy by code (`:322` – `:378`).

**The capital-gains summary** (`CapitalGainsSummaryService.java:60` – `:179`) is what tax planning reads.
- **Rows:** those sold within the year (by sell date), grouped into buckets of equal asset type, sub-class, STT evidence on each side,
  venue on each side, acquisition, buy date and sell date.
- **What a bucket publishes:** consideration, cost and each side's charges by code plus misc, never a gain.
- **STT evidence:** `PAID` when the breakdown has STT above nil, `LEVIED_NIL` when its line is ₹0 (a small trade's tax rounds to nothing, D-1633), `NOT_PAID` when it has no line, `UNKNOWN` when there is no breakdown or a fund unit's has no line. The tax side asks the law about a nil or unknown side.
- **A sale without its charges by code** (W-643): one that bore broker charges but kept no breakdown joins no bucket and is listed under
  `salesWithoutFacts`, once however many lots it took, with the amounts to enter; a tax is refused while one is listed.
- **A sale that rests on an opening of unknown cost** (W-741) is listed the same way, with the units of unknown cost.

**Analytics** (`AnalyticsService.java:49` – `:283`), from the stored rows, held trades left out:
- **The summary:** invested (price × quantity of lots), realised profit (the own account's capital gains), and trade counts.
- **The allocation:** invested by asset type and its share.
- **Performance:** wins, losses and break-evens from `trade_outcomes`, a sale counted once on what its rows add up to (W-839); their averages;
  the ratio, absent with no loss; average holding days, by lot; sell ÷ buy value; the best and worst stock.
- **XIRR:** over buy and sale cash flows with charges. Open lots are valued at the caller's `currentPrices` today. A stock without a
  price is left out whole and named.

**The export** writes `assets` (grouped as the views group them, filtered), every transaction, or a one-row template, as `.xlsx`
(`EntityExportService.java:45` – `:102`).

**A property sale** is one `trade_outcomes` row (`PropertySaleService.java:65` – `:349`):
- quantity 1, the cost and price to paise, and the expenses by `PropertyExpense` code on each side;
- `LAND_OR_BUILDING`, its `acquisitionMode` as entered (`PURCHASE` when left out; `GIFT`, `WILL` or `INHERITANCE`,
  W-226; `PARTITION`, `LIQUIDATION` or `DISSOLUTION`, W-453c), the account `SELF`;
- no lot, transaction or P&L entry;
- its id a digest of user, name and both dates, so the same sale is refused a second time;
- its stamp duty value in `stamp_duty_value` (V27, W-088g6), beside the price and never in place of it: which one is
  taxed is the tax side's (`CG-FULL-VALUE-STAMPDUTY`). A sale stored before V27 has none. The capital-gains summary
  makes each property sale a bucket of its own (its id in the key), since its value is compared with its own price.
- its improvements in `improvements_json` (V28, W-088g7) as entered, each a date and a cost, read through
  `PropertyImprovementListConverter`: portfolio refuses one dated outside the ownership, and which count as a cost of
  improvement is the tax side's (`CG-COST-IMPROVEMENT`). A sale stored before V28 has none.
- its valuation in `valuation_date`, `valuation_fair_market_value` and `valuation_stamp_duty_value` (V29, W-088g8) as
  entered: a fair market value on a date, and the stamp-duty value then where one is available. Entering it is the owner's
  election; whether it is taken as the cost of acquisition — the date it must be for, the asset, the cap — is the tax side's
  (`CG-COST-FAIR-MARKET-VALUE`). A sale stored before V29, or entered without one, has none (`PropertyValuation.storedOn`).
- its agreement in `agreement_json` (V30, W-088g6b) as entered, read through `PropertyAgreementConverter`: the date of the
  agreement that fixed the price, the stamp-duty value on that date, and each payment towards the price with its date and
  `PaymentMode`. Entering it is the owner's choice; whether the value is taken — the dates, and which modes count each
  year — is the tax side's (`CG-FULL-VALUE-STAMPDUTY`'s `agreementPaymentModes`). A sale stored before V30, or entered
  without one, has none.
- for a property received by gift, will or inheritance, its previous owner in `previous_owner_json` (V31, W-226) as
  entered, read through `PropertyPreviousOwnerConverter`: the date they acquired it, their cost — or, where it cannot be
  ascertained, the property's fair market value that day in its place (`fairMarketValueRupees`, W-453a) — their acquisition
  expenses by `PropertyExpense` code and their improvements, each dated within their ownership. The seller's own cost and
  acquisition expenses are nil; the row's buy total is the previous owner's cost and expenses, so its net profit is not
  divided by nil (the value standing for the cost where it is entered). Which modes take the previous owner's facts, and
  which of them count, is the tax side's (`CG-COST-PREVIOUS-OWNER`); whether the value stands for a lost cost, and whether
  their charges are added to it, is the tax side's too (`CG-COST-PREVIOUS-OWNER-VALUE`). A sale stored before V31, or bought, has none.
- the amount taxed as the seller's income when they received the property, in `taxed_on_receipt` (V32, W-453b), as entered
  (`taxedOnReceiptRupees`, above nil): a gift from someone not a relative, or a purchase below its stamp-duty value. Any
  mode may carry it; the row's buy total is then what was paid plus it. Whether it goes into the cost, and in place of a
  previous owner's, is the tax side's (`CG-COST-TAXED-ON-RECEIPT`). A sale stored before V32, or entered without it, has none.

### Evidence for an unlisted share (W-805 to W-807)

Use `PUT /api/v1/me/portfolio/holding-entries/{id}/share-evidence` on the caller's live entry. Repeating the same
body is safe. A replacement affects sales of the share and marks the holder's corresponding draft years for review.
All values are rupees per share. The instrument still needs the historical `NOT_LISTED` observation.

- On a seller's trade, send `offer` with `transferredOn`, `listedOn`, `listingExchange`, `valuedOn` and
  `valuePerUnitRupees`. The prescribed value must be documented on the transfer day and no higher than the price.
  The listing must be later. The tax calculation requires recorded seller STT and a qualifying acquisition.
- On the original purchase or credit, send `acquisition` with `acquiredOn` and `choice`. For `ACTUAL_COST` omit
  the valuation fields. For `FAIR_MARKET_VALUE` supply `valuedOn` and `valuePerUnitRupees` on that date's units.
  The choice applies to subsequent partial sales of the same lot. A custody transfer is not a new acquisition.
- A sale stored before V86 names no purchase. Recording an acquisition replays the holding and writes the missing
  link; no amount changes. A sale the replay cannot tie to one purchase is listed in `salesNotTraced`, and the choice
  is not used for it (W-752, `trade/service/SaleSourceLinks.java`).
- For a gift, will or inheritance, also supply `receivedOn` and `taxedOnReceipt`. The acquisition date is the
  previous owner's. A taxed receipt or an unresolved first year is outside this calculation.

V86 records the single acquisition entry id on newly generated sale rows. Older rows without the link cannot take
an election until rebuilt from the source. The app does not guess a link by matching stock, price and day.

### Worked examples (by hand)

**A V2 sale across two lots.** V2 buys of 10 at ₹100 on 2 Jun 2025 (lot A) and 5 at ₹120 on 3 Jun 2025 (lot B); a sale of 12 on 4 Jun 2025.
- **Eligible:** both lots, oldest first.
- **Lot A:** 12 ≥ 10, so it is taken whole. 10 are matched, and A, left with 0, is deleted.
- **Lot B:** 2 are left to sell, so 2 of its 5 are matched, and B keeps 3 at ₹120.


**A buy charge taken once** (the case `LotChargeAllocatorTest.deduct_acrossSuccessiveSells_sumsToWhatWasPaid`
asserts). A lot of 3 that paid ₹10, sold one unit
at a time:

| Sale | Held before | Paid − taken | Share | Taken so far |
|---|---|---|---|---|
| 1 | 3 | 10.00 | 10.00 × 1 ÷ 3 = 3.333… → 3.33 | 3.33 |
| 2 | 2 | 6.67 | 6.67 × 1 ÷ 2 = 3.335 → 3.34 | 6.67 |
| 3 | 1 | 3.33 | 3.33 × 1 ÷ 1 = 3.33 | 10.00 |

Before B-7 / B-8 the full ₹10 was divided by what remained each time: 3.33 + 5.00 + 10.00 = ₹18.33.

**One sale from outcome row to P&L** (V2, ₹0 charges). Buy 10 at ₹100 on 10 Jan 2026; sell 4 at ₹150 on 5 Mar 2026.
- **The row:** cost 4 × 100 = ₹400, sale value 4 × 150 = ₹600, net ₹200, 54 days held, year `2025-2026`.
- **The P&L:** `2025-2026` → EQUITY → DELIVERY → March → first half each gain purchase 400, sale 600, profit **₹200**. The lot keeps 6.

**The P&L and analytics scenarios** `ProfitAndLossGapAuditIntegrationTest` asserts (W-264d's table; Zerodha equity delivery, ₹0 charges):

| Scenario | Expected |
|---|---|
| V2: 10 @ ₹100 (10 Jan 2026), sell 4 @ ₹150 (5 Mar 2026) | ₹200 for `2025-2026`, in March's first half |
| Sales on 31 Mar 2026 and 1 Apr 2026, ₹50 gain each | ₹50 in `2025-2026`, ₹50 in `2026-2027` |
| Sales on 15 and 16 Mar | ₹50 in each half |
| The P&L read as `2025-26`; as `2027-2028` with nothing traded | 400 naming `2025-2026`; 200, empty |
| The summary after the first scenario plus a buy held by a pending bonus | `totalTrades` 2; invested 6 × ₹100 = ₹600 |
| The allocation after the first scenario | EQUITY ₹600, 100 % |
| One win of ₹200, no loss | `winLossRatio` absent, not 0.0 |
| XIRR: buy 10 @ ₹100 on 1 Jan 2025, sell 10 @ ₹110 on 1 Jan 2026 | 10 % (1,100 ÷ 1,000 − 1 over 365 days) |
| The same plus a held buy | still 10 %: the held buy is no cash flow |
| TCS and INFY held, a price for TCS only | INFY left out whole and named |
| TCS priced twice | 400 naming TCS |

## 6. Configuration

| Property | Shipped | Effect |
|---|---|---|
| `app.portfolio.idempotency.window-seconds` | 60, every profile (`application.yaml:132`) | the fingerprint window; 0 turns the fingerprint fallback off; absent stops the start (`trade/config/IdempotencyProperties.java:23` – `:40`) |
| `app.portfolio.trade-exchanges.accepted` | EQUITY and MUTUAL_FUND: NSE, BSE; BOND and GOLD_BOND: NSE, BSE, OFF_EXCHANGE; FD and INSURANCE: OFF_EXCHANGE (`data/portfolio/trade-exchanges.yaml:9` – `:14`) | the exchanges a trade may name; a type not listed accepts none; absent stops the start (`trade/config/TradeExchangeProperties.java:19` – `:34`) |

A trade spanning several tables is all-or-nothing under PostgreSQL's own ACID transaction (`@Transactional`,
`PortfolioService.java:80`) — unconditionally, unlike the Mongo era's `app.mongodb.transactions-enabled` flag and replica-set
requirement, both gone with the port (W-337e).

## 7. Tests

| Class | Cases |
|---|---|
| `PortfolioGapAuditIntegrationTest` | 62 |
| `PortfolioIntegrationTest` | 43 |
| `PortfolioServiceTest` | 36 |
| `CallerMistakeIntegrationTest` | 16 that reach a trade route |
| `AssetRequestParserTest` | 15 |
| `TransactionServiceIdempotencyTest` | 10 |
| `TradeCorporateActionsTest` | 5 |
| `TradeCollisionRetryTest` | 7 |
| `TransactionServiceTest`, `TransactionServiceChargesTest`, `TradeFingerprintTest` | 5 each |
| `SecurityMovementServiceTest`, `SecurityMovementIntegrationTest` | 12, 5 |
| `UserRecordsErasureServiceTest`, `NoCardCostBasisIntegrationTest` | 4 each |
| `LotChargeAllocatorTest`, `EarlierQuarterHoldIntegrationTest` | the allocation; the earlier-quarter hold |
| `ProfitAndLossServiceTest` | 40 |
| `TradeOutcomeRecorderTest` | 29 |
| `CapitalGainsSummaryServiceTest`, `CapitalGainsSummaryTest` | 23, 17 |
| `AnalyticsServiceTest`, `AnalyticsIntegrationTest` | 14, 13 |
| `ProfitAndLossGapAuditIntegrationTest` | 12 (§5) |
| `ProfitAndLossIntegrationTest`, `PropertySaleIntegrationTest` | 10, 9 |
| `EntityExportIntegrationTest`, `PropertySaleServiceTest` | 6, 6 |
| others | `tax.planning`'s capital-gains adapter tests read the summary |

Counts are `@Test` / `@ParameterizedTest` annotations per file (grep), not executions. `portfolio.event`'s and `portfolio.charges`' tests drive
these routes too.

## 8. Known gaps (1 – 9 placed as W-385, D-911; 10 – 18 as W-386, D-912)

1. **Fixed by W-385a (D-1070): a caller could overwrite any stored transaction, another user's included.** `AssetRequest.tempTransactionId`
   bound from the body and became the saved row's id. The field is now absent. A body naming it gets a 400 naming the field
   (`TradeIdOwnershipIntegrationTest`). Runbook §1.4 counts any row taken over before.
2. *Fixed by W-385b (D-1081).* A sale took lots of any segment: delivery 10 + intraday 5, an intraday sale of 5 left delivery 5 and
   intraday 5. The lookup (`PortfolioRepository.findEligibleHoldingsForSell`) and the upload's rounding check
   now keep to the sale's segment. Runbook §1.9 counts stored rows that crossed.
3. *Fixed by W-385b (D-1081).* One date's lots were not ordered. The lookup now orders by date, creation time, then id, as `OLDEST_FIRST` does.
4. *Closed by W-385c (D-1096).* `AssetRequest`'s field checks stay in the service, which the body, the upload and the broker import
   all go through (`PortfolioService.java:222` – `:233`); a body's `email` other than the caller's is refused and the token's is used;
   `tempTransactionId` no longer binds (gap 1); `orderExecutionTimestamp` is removed, so a body sending it answers 400 naming it.
5. *Fixed by W-385c (D-1096).* An idempotency key was unique across users but looked up per user: a second user sending a key the first
   used answered 500 and lost the trade. V21 makes the index `(email, idempotency_key)`, as held trades'; runbook §1.12.
6. *Closed by record (D-1136).* **Unpaged lists:** `/stocks`, `/mutual-funds`, `/stocks/search`, `/stocks/{stockCode}`, `/assets/search`
   and `/temporary-transactions` answer whole lists (`PortfolioController.java:76` – `:103`; `TemporaryTransactionsController.java:26` – `:30`).
   Owner ruling: keep all six unpaged — per-user holdings and held trades are naturally bounded.
7. **The wall clock and dead weight.**
   - **The wall clock:** closed by W-402 (D-959): the future-date refusal, `daysHeld` and a dateless trade's date take "today" from
     the app's `Clock` (the business zone, D-958), and the fingerprint window and `submitted_at` are UTC from it; `ArchitectureTest`
     refuses a bare `LocalDate.now()` / `LocalDateTime.now()`.
   - *Fixed by W-385d (D-1105).* `recordTransaction` defaulted a missing date to today, which no path reached: both callers refuse a
     dateless trade first (`PortfolioService.java:291` – `:293`). The default is gone.
8. **Conventions.** *Fixed by W-385e (D-1106):* `PortfolioController` and `TransactionController` take `@RequiredArgsConstructor`, as
   CLAUDE.md asks. *Fixed by W-385f (D-1118):* the erase answer printed the user's email and had a 200 "partially deleted" answer that
   no caller could reach (the wipe is one transaction, so a failure answers 500 and erases nothing); it names no email, and the partial
   report is gone. `MongoTemplateService` and `PortfolioIndexInitializer` — the latter's own instance of
   this same gap, catching `RuntimeException` to start without an index — are both gone with the port to Postgres (W-337e): indexes are
   now declared on the Flyway migration, which either applies cleanly or fails the deploy outright.
9. *Fixed by W-385g (D-1140).* Four requests added (`Portfolio/`).
   **Four routes have no request in `api-collection/`** (grep at `41a7123`): `GET …/mutual-funds`, `POST …/stocks/search`, and the two
   admin holdings reads.

10. *Fixed by W-386a (D-1079).* A V2 sale's buy charges by code were a share of the **whole** buy breakdown each time, so a lot sold
    in pieces handed the tax side more than was paid (a 3-share lot's STT of ₹3.00 sold singly: 1.00 + 1.50 + 3.00 = ₹5.50). Each sale now
    takes its share of what is left of each code. Runbook §1.7 counts stored lots that could have been reached.
11. *Fixed by W-386b — removed.* The trade-outcome rebuild's rows differed from the live ones (same-day V2 buys merged, lots named
    `lot-{stock}-{date}`, no charge breakdown, no bought-on-or-before bound). It and the assets and P&L rebuilds had run on staging and
    prod in W-348b (D-843, D-849) and nothing called them since, so all three are gone; `RetiredRebuildRoutesIntegrationTest` holds the 404s.
12. *Fixed by W-416c (D-1193).* The V1 P&L added raw doubles at the fortnight, the drift B-5 names, through a V1 sale's
    `@Deprecated(forRemoval = true)` method; both went with V1.
13. *Fixed by W-386c (D-1097).* A sale with a corporate-action type, and a trade with no side, handed to the buy fold reached no figure, the
    second with only an error log; both are now refused naming the trade (`ProfitAndLossService.dispatch`).
14. *Fixed by W-386d (D-1098).* The transactions export ignored the request's filters and wrote held trades as if recorded; it now
    applies the search filters to recorded trades (`TransactionService.exportedTransactions`).
15. *Fixed by W-386e (D-1101).* Javadoc that was no longer true: `ProfitAndLossService` linked an old package's `ProfitAndLossEntity` and
    `AccountType`, and described an `EQUITY` gate and Phases B and C that are gone; `RealisedProfits` described a `yearlyBrokerCharges`
    hierarchy; `ProfitAndLossContext.from` carried an orphaned second Javadoc block.
16. **The wall clock:** closed by W-402 (D-959): `calculateXirr`'s date, the export's file name and template rows take the app's
    `Clock` (the business zone's date and time); the summary's `lastUpdated` is UTC from it. The capital-gains summary's `asOf`, `Instant.now()` until then, is `clock.instant()` since
    W-386f (D-1103).
17. **Conventions:** *fixed by W-386g (D-1107):* `ProfitAndLossService`, `EntityExportService` and `EntityExportController` take
    `@RequiredArgsConstructor`. *Fixed by W-386i (D-1116):* `PropertySaleRequest` carried no constraint, so its `@Valid` checked nothing;
    a missing name, date or expense map, or a cost or price not above nil, is refused at the boundary naming the field. The order of the
    dates and the expense codes stay in `PropertySaleService`.
18. *Fixed by W-386h (D-1112).* `updateProfitAndLoss(…, precomputed)`'s Javadoc said an empty `Optional` is not priced again and
    named `null` and a "shadow record"; an empty one prices and records the trade and writes no charge summary
    (`ProfitAndLossService.java:528` – `:533`, `:554` – `:556`), as the Javadoc now says.

## 9. Not covered here

- Which charges reduce a gain, the term and the tax: the tax side, `tax.engine` and `tax.planning` (W-357b9, W-357b10).
- What a corporate action does to a lot: `docs/modules/event.md`. What a trade is charged: `docs/modules/charges.md`.

## 10. Names the code cites from the retired trade-ledger design

The trade ledger's notes (`docs-history-m1:docs/trade-ledger/`) numbered their work TL-n and their findings B-n. These are the ones the
code still cites, each as the notes stated it, with what holds today.

| Name | What it says | Today |
|---|---|---|
| TL-6 | The trade-outcome rework: segment on each row, V2 writing itemised outcome rows, gains split by classification | rows carry `segment`; the P&L files gains by asset type and segment, facts only (`RealisedProfits.java:30` – `:37`) |
| TL-7 | Trade idempotency: a client key, unique-indexed; a fingerprint inside a short window when none; a repeat returns the first result; two identical trades on one day both accepted | as decided (§5 "Recording a trade") |
| TL-8 | Money stays `double`, and every stored amount is canonicalised to paise through `TMoney` (Option B); `BigDecimal` end to end (Option C) waits for a trigger | as decided (`shared/util/money/TMoney.java`). The five triggers, verbatim below |
| B-4 | `profit_and_loss` and `assets` could not be rebuilt from `transactions` | closed: both rebuilds (W-283, D-575; W-283a3, D-586), run in W-348b and removed by W-386b |
| B-5 | V1 accumulated with raw `+=` | closed: the V1 fortnight's raw adds went with V1 (gap 12, W-416c) |
| B-6 | Pro-rating lost a paisa across lots | fixed: each code allocated cumulatively, the parts summing to the whole (`TradeOutcomeRecorder.java:105` – `:123`) |
| B-7 | A lot's buy charge was charged again on every partial sale (₹18.33 for ₹10 paid) | fixed for the rupee total (`LotChargeAllocator`) and, by W-386a, for V2's breakdown by code |
| B-8 | V1 had the same over-allocation | fixed in code; **the stored rows written before the fix** were left as a data question (W-387), answered: W-348b rebuilt every row on staging and prod with the fixed code, and dev is a branch of prod since (D-1095) |

**TL-8's triggers** ("What would make Option C the answer"; any one of them, and the calculus changes):
- Sub-paise amounts ever need storing — a per-unit rate, an unrounded intermediate, a foreign currency.
- Multi-currency, which brings its own scale and rounding rules per currency.
- A regulator or auditor requires exact decimal storage. For a personal tracker this is remote; for anything filed on someone else's
  behalf it is not.
- Aggregation moves into MongoDB: database-side `$sum` over BSON `Double` reintroduces drift outside application control.
- Option B is tried and decays anyway: if the ArchUnit rule is fought rather than followed, the type should carry the guarantee instead.

`tax.engine` and `tax.planning` compute money as `Money`, not `double`, because two of these triggers fire for a tax computation
(`docs/taxplanning-design/19-engineering-foundations.md`).
