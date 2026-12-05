# W-351a — the portfolio review: findings

Pass a of W-351 (`plans/W-351.md`, `plans/W-351a.md`; D-1250). Each finding gives the class it belongs to
(`plans/W-351.md`'s nine), the lines read, an input with the wrong output it gives, a severity and the row placed.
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

**Met and left to their rows:**
- `ChargeRecordingGatewayImpl` hands no plan code: W-210, parked.
- Concurrent pricing of one transaction: W-308, parked.
- Class 8, noted for W-351e: no test sells a holder-less lot (A-3), and none reads an imported trade's execution
  time (A-1).
