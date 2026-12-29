# `portfolio.template` — the transaction upload template and its columns

> W-357b3 (D-903), rewritten by W-372 (D-1169) from the code on branch `w-382f` on 2026-12-02. Every claim cites the file it was
> read from. Template: `docs/taxplanning-build/plans/W-357b.md` (tag `docs-history-m3`) C2a.

## 1. Purpose

The package gives a person the blank spreadsheet they fill in to upload trades, and the list of its columns. Both are the upload's own
column list, so the form, the list and the upload cannot disagree (W-372).

## 2. Boundaries

- A package of the `portfolio` module; it was the module `helper` until W-675 (D-1650).
- It calls `portfolio`'s `EntityExportService.template()` for the form and `AssetRequestParser.columns()` for the list
  (`portfolio/template/controller/TemplateController.java`).
- Nothing depends on it. The file answer types it used to hold (`FileStream`, `FileType`, and `FileHelper`, now `Attachments`)
  moved to `shared/web` (W-372), so the rest of `portfolio` does not use this package.
- URL segment `templates` (`shared/web/ApiZones.java`).

## 3. Routes

Both are in the **public** zone (`@PublicApi`): no token.

| Method and path | Answer | Where |
|---|---|---|
| `GET /api/v1/public/templates` | `transactions-template.xlsx` as an attachment, media type `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`: the upload form with one sample row | `TemplateController.getTemplate`; `EntityExportService.template()`; `shared/web/Attachments` |
| `GET /api/v1/public/templates/fields` | a JSON array of the 19 column names the upload reads, in the form's order | `TemplateController.getTemplateFields`; `AssetRequestParser.columns()` |

No route takes a parameter or a body, so none refuses a caller.

## 4. Stored data

None.

## 5. Behaviour

- **One list.** `AssetRequestParser` holds its columns in an ordered map (`COLUMN_TYPES`): STOCK CODE, STOCK NAME, EXCHANGE NAME,
  BROKER NAME, ACCOUNT HOLDER, SEGMENT, ASSET TYPE, MATURITY DATE, PRICE, QUANTITY, TRANSACTION TYPE, TRANSACTION DATE,
  BROKER CHARGES, MISC CHARGES, ORDER ID, ORDER EXECUTION TIME, TIME ZONE, COMMENTS. `/fields` answers them, and
  `PortfolioExportColumns.TRANSACTION_TEMPLATE` lays out the same columns in the same order.
- **The sample row** (`EntityExportService.templateRow`) fills every column, the order time written as text in the form the upload
  reads (`yyyy-MM-dd'T'HH:mm:ss`, `TCollectionUtil.DATE_TIME_FORMAT`) and the zone `Asia/Kolkata`, the entity's default.
- **The template needs no caller:** `EntityExportService.template()` takes no user; the `transactions-template` case of
  `POST /api/v1/me/portfolio/stocks/download` uses the same form, with the caller's column selection.
- **A template from before W-372** begins with an EMAIL column and lacks the three order columns. It still uploads: the upload reads a
  heading it does not know as nothing (`AssetRequestParserImpl.getCellDetail`, `ExcelDataType.NULL`) and reads the order columns as
  optional (`AssetRequestParser`, `getOrDefault`); `AssetRequestParserTest` uploads such a file. The columns a
  row cannot be read without are `NEEDED_COLUMNS`; a sheet lacking one is refused by its name (W-859).

## 6. Configuration

None.

## 7. Tests

- `TemplateIntegrationTest`: the form's media type, file name and headings; `/fields`; the removed sample-label routes answer 404.
- `EntityExportServiceTest`: the form read back by the upload gives its sample trade, order columns included.
- `PortfolioExcelExporterTest`: the form's headings.
- api-collection: *Transactions / Template | Download*, *Transactions / Template | Fields*.

## 8. Known gaps

None. W-372 (D-1169) closed the six D-903 found: the sample shipping label (routes, `ShippingLabel`, `templates/shipping-label.html`)
is removed; both routes are tested; `/fields` and the form are the upload's list; `.xlsx` files carry the `.xlsx` media type;
the template takes no `null` user; the cycle with `portfolio` is gone with the star import, the hand-written constructor and the
unread `FileType.contentType`.
