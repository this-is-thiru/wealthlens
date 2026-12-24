# What W-650 changes for the front end

For the session that changes `wealthlens-fe`. Each route and field was read from the code on branch m1.73 (D-1631, D-1632). Release the UI with
this backend: the removed routes answer 404. Request bodies are in `api-collection`, folder "Broker Imports".

## Removed routes, and what replaces each

All under `/api/v1/admin/portfolio`, `SUPER_USER` as before.

| Removed | Use instead |
|---|---|
| `GET /instrument-aliases` | `GET /instruments`: each instrument carries its `aliases` |
| `POST /instrument-aliases` | `POST /instruments/confirmations`, the row's `identifiers` |
| `PUT /instrument-aliases/isins/{isin}/validity` | the same call: the ISIN in `identifiers` with `validFrom` and `validTo` |
| `GET` and `POST /instrument-bond-facts` | `GET /instruments`; `bondFacts` in the confirmation |
| `GET`, `POST` and `DELETE /instrument-business-trusts` | `kind`: `REIT` or `INVIT` in the confirmation; a wrong kind is confirmed again |
| `GET` and `POST /instrument-maturities` | `GET /instruments`; `maturesOn` in the confirmation |

`/instrument-fund-shares`, `/instrument-valuations` and the fold route keep their paths.

## New routes

- **`GET /instruments`** (`page`, `size`): a page, by stock code, of `{stockCode, name, assetType, kind, category, bondFacts: {listed, marketLinked}, maturesOn,
  confirmedAt, aliases: [{kind, brokerName, value, stockCode, validFrom, validTo}]}`. `kind` and `confirmedAt` are null until the owner confirms: show
  those first.
- **`POST /instruments/proposals`** (multipart, repeatable `files`): NSE's, BSE's and AMFI's lists as downloaded. Answers `{proposals, unsettled:
  [{stockCode, reason}], unchanged}` and stores nothing.
- **`POST /instruments/confirmations`**: `{"instruments": [{stockCode, name, kind, category, identifiers, bondFacts, maturesOn}]}`. A proposal is already
  in this shape, so the screen sends back the ones the owner ticks. All are stored or none; the answer is the instruments as `GET` gives them.
  `name`, `kind` and `category` are written as sent; `identifiers` adds; `bondFacts` and `maturesOn` left out keep what is on file.

`kind` is `COMPANY_SHARE`, `EXCHANGE_TRADED_FUND`, `REIT`, `INVIT`, `MUTUAL_FUND`, `BOND` or `GOLD_BOND`. An identifier's kind is `ISIN`, `NSE_SYMBOL`, `BSE_NUMBER`
(new, no broker), `SCRIP_CODE` or `BROKER_SYMBOL` (each names its broker).

## Changed answers

| Route | Change |
|---|---|
| `GET /api/v1/admin/corporate-actions/staged` | new `exchangeCode`, what the exchange calls the stock (a number for BSE); **`stockCode` can now be null**, when no stock on file is that one. Show `exchangeCode` and the company's name then, and do not offer to promote |
| `POST …/staged/{id}/promote` | refused (400) while the row's stock is not on file, or when `stockCode` is another stock's |
| `GET /api/v1/me/tax/profiles/{id}/capital-gains/{year}` | new `salesWithoutFacts: [{assetType, stockCode, soldOn, quantity, missing}]`. The year answers instead of failing; while the list is not empty, say the year is incomplete and show no total. Each `held` lot has `estimatedFromYear`. `facts.sttOnAcquisition` and `facts.sttOnTransfer` have a new value, `LEVIED_NIL`: the tax was rounded to ₹0; show it as "₹0 after rounding", never as "not paid" |
| `GET /api/v1/me/tax/profiles/{id}/held-assets` | each lot has `estimatedFromYear` (the earlier year its fund figures came from, such as `2025-2026`, else null: mark the term as an estimate) and `saleRoutes: {onExchange, offExchange}`, each `{term, termRow, monthsRead, longTermFrom, note}`, for a gold bond only. The Excel file has three more columns |
| `POST …/stock-codes/{code}/fold` | the counts no longer have `bondFacts` |
| `POST /api/v1/me/portfolio/transactions/broker-imports` | an IPO or buyback row of a stock not on file is held with the others, under Pending trades, instead of refusing the file |

## New refusals to show as they are written (400, `detail`)

- A trade of a stock not on file, or of another asset type than its instrument's: "INFY is on file as EQUITY, so it cannot be recorded as MUTUAL_FUND".
- A tax over a year with a fund's or exchange-traded fund's sale whose figures are not registered. An exchange-traded fund needs them from now on.
- A sale of an exchange-traded fund that is not equity-oriented, such as silver: "No rule on file says how long …".

## What the screens can now drop

The asset type of a stock on file is known: a trade form can fill it from the instrument and lock it. The separate tabs for aliases, ISIN days,
bond facts, trusts and maturities become one instrument screen: a list, its unconfirmed rows first, an upload of lists, and one edit form.
