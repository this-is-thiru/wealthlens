# W-351a — the portfolio review: findings

Pass a of W-351 (`plans/W-351.md` (tag docs-history-m6), `plans/W-351a.md` (tag docs-history-m6); D-1250). Each finding gives the class it belongs to
(`plans/W-351.md` (tag docs-history-m6)'s nine), the lines read, an input with the wrong output it gives, a severity and the row placed.
"By reading" means the failure follows from the cited lines and the failing test is the first step of its fix item;
no code was changed or run in this pass.

**Severity:**
- **S1:** wrong stored data.
- **S2:** a wrong figure a user sees.
- **S3:** a refusal or noise.
- **S4:** a standard, or a latent hazard.

## Slice S1 — the trade path (read 2026-12-05)

**Read whole:**
- `PortfolioService`, `TransactionService`, `TradeCollisionRetry`, `TradeFingerprint`, `RoundedUnitsSale`,
  `LotChargeAllocator`, `TradeFigures`, `ChargeRecordingGateway`;
- `PortfolioRepository`, `TransactionRepository`;
- `AssetRequest` (`asTransaction`, `asAsset`), `StoredAssetRequest`;
- `TemporaryTransactionService` (read early, because the redrive calls it; S3 reads it again for corporate
  actions).

### A-1 · S1 · class 1 (a copy missed) — an imported or released held trade loses its execution time → W-466

- **Where the time is lost:**
  - The broker import sets each trade's execution time on its request (`BrokerTradebookImport.java:157`).
  - The trade then passes `TradeCollisionRetry.addImportedTradeV2`, which records a JSON copy of the request
    (`TradeCollisionRetry.java:68`, `:118` – `:119`).
  - The copy uses `TJsonMapper`'s plain mapper (`TJsonMapper.getJsonMapper`, no mix-in), and
    `AssetRequest.orderExecutionDateTime` is `@JsonIgnore` (`AssetRequest.java:84` – `:86`).
  - So the copy has no time; `asTransaction` writes `orderExecutionDateTime()` = null (`AssetRequest.java`
    `asTransaction`), and `transactions.order_execution_time` is stored NULL.
- **Held trades too:** a held trade released through `TradeCollisionRetry.recordHeldTrade` (`:72`) loses the time
  the same way, although its stored request kept it (`StoredAssetRequest`, W-408).
- **Paths that keep the time:** the upload and the redrive copy nothing. The redrive is held by
  `PortfolioIntegrationTest.redriveTemporaryTransactions_whenAnUploadedTradeHeldItsOrderTime_recordsThatTimeInUtc`
  (`:481` – `:514`). No test reads an imported trade's `orderExecutionTime` (grep of `src/test`).
- **Input → wrong output:** a Zerodha tradebook row executed 2026-01-15 10:30 IST, imported →
  `GET /api/v1/me/portfolio/transactions` shows `orderExecutionTime` null (expected 2026-01-15T05:00:00Z). The export's
  "order execution time" column (`PortfolioExportColumns.java:108` – `:109`) is blank.
- **Stored data:** every trade imported since W-440c1 on each database. The fix item counts them read-only and says
  whether the time can be recovered (the import file is not stored).

### A-2 · S1 · class 6 (one value standing for many) — the retry fingerprint cannot tell a delivery trade from an intraday one → W-467

- **What the fingerprint leaves out:** `TradeFingerprint.of` hashes the email, stock, broker, holder, asset type,
  side, quantity, price and date (`TradeFingerprint.java:27` – `:38`). It leaves out the segment, the exchange and
  the account type, which `ofRow` includes (`:48` – `:63`).
- **How it is used:** a JSON trade with no idempotency key that matches a fingerprint within the window is answered
  as a replay and not recorded (`TransactionService.java:82` – `:94`). The window is 60 s (`application.yaml:141`, `window-seconds: 60`).
- **Input → wrong output:** two JSON buys of 10 X at ₹100 on one day, no key, 20 s apart, one `DELIVERY` and one
  `INTRADAY` → the second answers "Transaction already recorded; this submission was a repeat and changed nothing",
  and the intraday lot is never stored. The same holds for one trade on NSE and one on BSE.

### A-3 · S3 · class 2 (a match that cannot match) — a trade with no account holder can be bought but not sold → W-468

- **A holder is optional:** a JSON trade or an upload row may name none (`AssetRequestParser.java:120` –
  `:128`, W-285, D-605). Nothing in `validateAssetRequest` requires one (`PortfolioService.java:166` – `:178`).
- **The sale's lookup cannot match it:** the lookup compares `a.accountHolder = :accountHolder`
  (`PortfolioRepository.java:32` – `:35`). In JPQL, `=` with a null parameter matches no row; the alias lookup
  handles null explicitly for this reason (`InstrumentAliasRepository.java:17`). `RoundedUnitsSale` uses the same
  lookup (`RoundedUnitsSale.java:36` – `:37`).
- **Input → wrong output:** buy 10 X with no holder, then sell 5 X with no holder → 400 "Not enough DELIVERY
  holdings of X to sell: 0 held, 5 sold" (`PortfolioService.java:493` – `:495`).
- **Tests:** every integration sale sets a holder (`PortfolioIntegrationTest.buildSellRequest`).
- **Not affected:** derived queries (for example `findByEmailAndBrokerNameAndAccountHolder`) generate `IS NULL`
  for a null argument.

### A-4 · S3 · class 5 (an order not fixed) — the redrive takes the temporaries in no fixed order → W-469

- **Where:** the redrive reads `findByEmailAndStatus(email, TEMPORARY)` (`TransactionRepository.java:57`, no order)
  and records each in turn (`PortfolioService.java:352` – `:394`).
- **Input → wrong output:** a BUY 10 X (1 May) and a SELL 10 X (2 May), both held behind a split. If the store
  returns the SELL first, it is refused "Not enough … holdings" and stays `TEMPORARY`, while the BUY is recorded.
  The answer is "Succeeded: 1, Failed: 1" where trade-date order gives "Succeeded: 2".
- **Today:** a second redrive recovers it, but the result depends on an order no column records (as W-342).

### A-5 · S4 · class 1 (a copy missed) — a redrive writes the processed trade over its temporary → W-470

- **What happens:** the redrive sets `tempTransactionId` (`PortfolioService.java:377`), and `asTransaction` makes it
  the new row's id (`AssetRequest.java`, `asTransaction`: `setId(tempTransactionId)` and
  `setSourceTempTransactionId(tempTransactionId)`). `TransactionEntity` (`:41`) has no `@Version` and does not
  implement `Persistable`, so `save` merges over the temporary row.
- **What is lost:** the stored request (`asset_request`, not set on the new entity), and the "original" that
  `sourceTempTransactionId` is said to point to (CLAUDE.md, "Transaction flow"). The id points at the row itself.
- **A false comment:** `PortfolioService.java:380` – `:383` says a re-filtered redrive created "a new temp record"
  and left the original alone; it overwrites the original.
- **The latent hazard:** a re-filtered row would carry `sourceTempTransactionId` = its own id, and its next redrive
  would find itself at `TransactionService.java:74` – `:79` and be marked `PROCESSED` without being recorded. Today
  that cannot happen, because the redrive checks the same predicate first, in the same transaction
  (`PortfolioService.java:368`).

### A-6 · S4 · class 9 (standards) — Javadoc still describing V1 and lot merging → W-471

- `LotChargeAllocator.java:19` – `:25` ("V1 and V2 both allocate", "V1 needs the figure …").
- `TradeFigures.java:4` – `:5` ("the migration and V1 unscaled").
- `TradeCollisionRetry.java:25` – `:26` ("may merge into an existing lot"; V2 creates a lot per buy).
- V1 went with W-416c (D-1193), lot merging with it.

## Slice S2 — outcomes and P&L (read 2026-12-05)

**Read whole:**
- `TradeOutcomeRecorder`, `TradeOutcomeService`, `ProfitAndLossService`, `CapitalGainsSummaryService`,
  `ChargeViewAssembler`, `PropertySaleService`.

**Read in part:**
- `TradeOutcomeEntity`: the id, the converters, `@JsonIgnore`. Its fields were compared by script with
  `TradeOutcomeContext`'s, since `TradeOutcomeService` copies one into the other through JSON. Every context field
  has its entity field; the entity alone has the property-sale fields and `id`.
- `ProfitAndLossEntity`: `@Version`, the converters.

**Every path that sells feeds `trade_outcomes` (class 7):**
- A V2 sale writes its rows (`PortfolioService.java:538` – `:540`) and then the P&L from those same rows
  (`ProfitAndLossService.java:138` – `:163`).
- A property sale writes its one row and, by design, no P&L (`PropertySaleService.java:36` – `:44`).
- Corporate-action disposals are read in S3.

### A-7 · S2 · class 6 (one value standing for many) — a sale's misc charge is rounded per lot, so the parts do not sum to the whole → W-472

- **Where:** each lot's share of the sale's misc charge is `TMoney.scale(sell.getMiscCharges() * sellShare)`
  (`TradeOutcomeRecorder.java:169`), rounded on its own.
- **Contrast:** the charge codes and the entered charge are split by running total so that they sum exactly
  (`:87` – `:123`, B-6). The misc charge is the one case still split the way B-6 replaced.
- **Input → wrong output:** a sale of 30 X taking three 10-unit lots, misc ₹100 entered → three rows of ₹33.33 =
  ₹99.99. The P&L's misc charges (`ProfitAndLossService.java:294`) and the capital-gains summary's transfer
  `miscRupees` (`CapitalGainsSummaryService.java:149`) are ₹0.01 short of what was paid.

### A-8 · S2 · class 7 (an aggregate not fed) — a holding's charge view leaves out a sale's entered charge → W-473

- **Where:** `ChargeViewAssembler.sellNote` sums each row's `sellChargeBreakup` (`:158` – `:163`). When the engine
  had no figure for a sale, its entered charge is kept beside the breakdown, never in it (`TradeOutcomeRecorder.java:39`
  – `:45`, `:72` – `:75`), and reaches only the row's `sellBrokerCharges` (`:164`). The user-entered misc charge is
  in no breakdown either.
- **Input → wrong output:** a sale on a day no rate card covers, `brokerCharges` ₹20 entered → the holding's
  `charges.sell.total` is ₹0.00 and `charges.total` leaves out the ₹20. Meanwhile the row's `sellBrokerCharges` is
  ₹20.00, and the P&L's brokerage includes it.

### A-9 · S4 · class 9 (standards) — dead code and more V1 Javadoc → W-471 (widened)

- **Dead code:** `ProfitAndLossService.foldSale` (`:165` – `:176`) has no caller (grep of `src/main` and
  `src/test`).
- **A literal:** `updateMonthlyReport` writes the literal 15 (`:238`) beside the `FORTNIGHT_BOUNDARY` constant it
  should use (`:50`).
- **Javadoc still naming V1:** `TradeOutcomeRecorder.java:28` – `:30` and `ChargeViewAssembler.java:92`.

**Carried to S3:**
- `TradeOutcomeRecorder.buyBreakupFor` (`:239` – `:245`) and `ChargeViewAssembler.buyNote` (`:134` – `:150`) read a
  lot's buy charges from its first buy transaction. A corporate action that copies a lot's `buyTransactionIds` onto a
  new lot (`CorporateActionService.java:606` copies `orderTimeQuantities`) may let two lots each claim the whole buy
  breakdown. S3 reads whether it does.

## Slice S3 — held trades, temporaries and corporate actions (read 2026-12-05)

**Read whole:**
- `corporate/CorporateActionService`, `CorporateActionRepository`, `LastlyPerformedCorporateActionRepo`;
- `HeldTradeService`, `HeldTradeRelease`, `StockRenameService`;
- `TemporaryTransactionService` (in S1).

**Checked and holding (class 1, class 5):**
- **A rename reaches every stored copy.** It moves every row keyed on the old code (`StockRenameService.java:54` – `:95`):
  - lots, transactions and the request each keeps;
  - held rows and their requests;
  - outcomes, aliases, fund shares, bond facts and the charge side;
  - other actions (`CorporateActionService.java:265` – `:288`) and the guards (`:294` – `:313`).
- **Actions run in a fixed order:** oldest record date, then priority (`CorporateActionRepository.java:31` – `:36`,
  W-314).
- **Held rows are answered in a fixed order:** execution time, then file row (`HeldTradeService.java:262` – `:265`).

**The question carried from S2 — answered: no double count.** A demerger's new lot gets no `buyTransactionIds` and no
charges (`CorporateActionService.java:599` – `:619`), so it claims none of the buy's breakdown. The parent keeps all of
it, which is A-13.

### A-13 · S2 · class 6 (one value standing for many) — a demerger splits the lot's price but not its charges → W-474

- **Where:** the parent lot's price becomes its main-company share (`CorporateActionService.java:589` – `:591`). The new
  lot's price is the demerged share (`:615` – `:616`). Neither touches the charges: the parent keeps every rupee of
  `brokerCharges`, `miscCharges` and its buy breakdown, and the new lot carries none.
- **Input → result:** a lot of 100 X at ₹1,000 with ₹200 of buy charges; a demerger at 1:10 and 86.49:13.51 →
  - X: 100 at ₹864.90 carrying the ₹200;
  - Y: 10 at ₹1,351.00 carrying ₹0.
  
  A sale of Y deducts none of the charges its cost bore, and a sale of X deducts all of them.
- **To decide, with the Act read:** whether the incidental cost of acquisition is apportioned with the cost (1961 s.49(2C)
  – (2D) and the 2025 Act's equivalent, read from the Gazette in the fix item). Then either split the charges by the
  price ratio, or publish them as facts and let the tax side apportion.

### A-14 · S1 · class 6 (one value standing for many) — a demerger allots fractions of a share → W-475

- **Where:** each lot's new quantity is `quantity × new / held`, unrounded and per lot (`CorporateActionService.java:614`).
- **Contrast:** a bonus sums each holder's lots and allots whole shares (`:370` – `:374`, W-312), as a depository credits
  them.
- **Input → wrong output:** lots of 7 X and 8 X with one holder, a 1:10 demerger → new lots of 0.7 Y and 0.8 Y, so 1.5 Y
  held where the depository credits 1. The half share can then be sold, and a reconciliation against the broker's
  holdings disagrees.

### A-15 · S2 · class 7 (an aggregate not fed) — a demerger records no transaction for the shares it allots → W-476

- **Where:** a bonus writes the allotment as a transaction and links the new lot to it (`processBonusSharesTxns`,
  `:418` – `:459`; `:391`). A demerger writes lots only (`:538` – `:541`, `:549` – `:577`).
- **Input → wrong output:** after a demerger of X into Y, `GET /api/v1/me/portfolio/transactions` and the export show
  no Y at all, though the holding exists.
- **Knock-on:** the new lot has no buy transaction, so its charge view has no buy note
  (`ChargeViewAssembler.java:134` – `:150`), and its trade-outcome rows record the adjusted price as the original
  (`TradeOutcomeRecorder.java:220` – `:229`).

### A-16 · S4 · class 9 (standards) → W-471 (widened)

- `demergeLots` mutates two lots from a `parallelStream` and gives both the same `action` instance (`:572` – `:573`).
- A demerger naming other than one stock is refused as "Invalid demerger ratio format" (`:560` – `:562`).

## Slice S4 — imports, reads, export, erasure (read 2026-12-05)

**Read whole:**
- `UserRecordsErasureService`, `PortfolioRecordErasure`, `BrokerTradebookImport`, `HoldingsReconciliationService`,
  `PortfolioQueryService`, `AnalyticsService`, `EntityExportService`, `InstrumentAliasService`.

**Read in part:**
- the parsers' row builders (`ZerodhaTradebook`, `UpstoxTradebook`, `FyersTradebook`: each trade's date and
  execution time);
- the Flyway `portfolio` and `corporate` migrations, for every table carrying `email`.

**Checked and holding:**
- **Class 1: erasure reaches every table that holds the user's email.** The portfolio and corporate tables with an
  `email` column are `assets`, `transactions`, `trade_outcomes`, `profit_and_loss` (`V9__portfolio.sql`),
  `broker_import_starts` (V16), `held_trades` (V17) and `lastly_performed_corporate_action` (`V2__corporate.sql`).
  `UserRecordsErasureService.erase` deletes each of them, and `user_charges` and `charge_accounts` too
  (`:54` – `:69`), in one transaction.
- **Class 3: every query's names exist.** Every repository query in this pass is JPQL or derived, over entity
  fields. Hibernate validates both at start-up against the schema, which the app checks (D-963). No native query was
  found in `portfolio` or `corporate`.
- **Class 5: the import's order is fixed.** Rows are sorted by execution time with a stable sort
  (`BrokerTradebookImport.java:166` – `:170`). Rows of a file that writes no time (Upstox funds,
  `UpstoxTradebook.java:116` – `:117`) keep the file's order. Whether that order is chronological is the broker's,
  not readable here.

### A-17 · S3 · class 7 (an aggregate not fed) — a broker import counts a row held behind a corporate action as recorded → W-477

- **Where:**
  - An imported row goes through `processTransactionV2`. When a corporate action not yet performed blocks it, the row
    is stored as a temporary and the answer is "Transaction stored as temporary …" (`PortfolioService.java:110` – `:114`).
  - `BrokerTradebookImport.recordRow` counts every answer except a replay as `RECORDED` (`:224`).
  - The import checked for temporaries only before it began (`:85` – `:87`).
- **Input → wrong output:** an import holding a trade of X dated after the record date of a split of X not yet
  performed → the import answers "1 recorded". The trade sits `TEMPORARY`, out of every holding, and nothing tells the
  owner to perform the split and redrive. The template upload counts the same case separately ("held back for a
  corporate action", `PortfolioService.java:298` – `:300`).

### A-18 · S2 · class 6 (one value standing for many) — XIRR reads each trade's entered charge, not the charge the engine computed → W-478

- **Where:**
  - `AnalyticsService.cashFlowOf` builds every cash flow from `TransactionEntity.brokerCharges` (`:240` – `:247`).
  - That field holds the figure the request sent (`AssetRequest.asTransaction`; the field's Javadoc,
    `AssetRequest.java:68` – `:73`).
  - A lot's cost and the P&L use the engine's computed total (`PortfolioService.java:454` – `:457`; the outcome rows).
  - A broker import sends no charge at all (`BrokerTradebookImport.asRequest`, `:142` – `:159`).
- **Input → wrong output:** an imported buy of 10 X at ₹100 that the engine prices at ₹c → XIRR's outflow is −₹1,000.00,
  where the lot cost and the P&L carry −(₹1,000 + c). Every imported trade's charges are missing from the return.

### A-19 · S4 · class 9 (standards) → W-471 (widened)

- **Stale Javadoc:** `UserRecordsErasureService`'s Javadoc (`:26` – `:32`) says insurance policies, salary profiles
  and tax computations are left out "deliberately" (CE-5), and that the login is untouched. All of it is out of date:
  - insurance and salary profiles are gone (W-373, W-159);
  - the tax side and the login are erased by their own `PersonalDataHolder`s, `TaxAccountErasure` and
    `LoginErasure`.
- **Left for W-351e:** `AnalyticsService.getPortfolioSummary` sums `realisedProfits` only, never
  `outSourcedRealisedProfits` (`:63` – `:69`). Whether an `OUTSOURCED` account's profit belongs in "total realised
  profit" is a product question, so it is listed here, not placed.

## Close — W-351a (2026-12-05)

- **Read:** all four slices of `plans/W-351a.md` (tag docs-history-m6).
- **Found and placed:** 19 findings, A-1 – A-19, as 13 rows:
  - Phase 1, in this order: W-466, W-467, W-468, W-469, W-472, W-473, W-474, W-475, W-476, W-477, W-478;
  - Phase 4: W-470 and W-471 (A-6, A-9, A-16, A-19).
- **By severity:**
  - S1, wrong stored data: A-1, A-2, A-14;
  - S2, a wrong figure: A-7, A-8, A-13, A-15, A-18;
  - S3, a refusal or noise: A-3, A-4, A-17;
  - S4, a standard or a latent hazard: A-5, A-6, A-9, A-16, A-19.
- **Changed:** no code.
- **For W-351e (class 8):**
  - no test sells a lot with no holder (A-3);
  - none reads an imported trade's execution time (A-1);
  - none demerges into more than whole shares (A-14).

**Met and left to their rows (S1 – S4):**
- `ChargeRecordingGatewayImpl` hands no plan code: W-210, parked.
- Concurrent pricing of one transaction: W-308, parked.
- Class 8, noted for W-351e: no test sells a holder-less lot (A-3), and none reads an imported trade's execution
  time (A-1).
