# Sources — the AIS / Form 26AS import (W-455)

Read 2026-12-04 (session 145, W-455 planning). READ = this session read the copy named. REPORTED = a non-official
copy or a search summary, not relied on.

| # | Fact | Copy | Status |
|---|---|---|---|
| 1 | "The prescribed income-tax authority … shall upload in the registered account of the assessee an annual information statement in such form and manner, within such time and along with such information, which is in the possession of an income-tax authority, as may be prescribed" — 2025 Act s.510(1); "registered account" is the e-filing account, s.510(2) | egazette 2025/265620, sha256 `7acfb16fd7f3db8b…` (pypdf text) | READ |
| 2 | Rule 245(1): the DG (Systems) "shall, under section 510, upload in the registered account of the assessee, an annual information system Form No. 168" containing (a) TDS / TCS, (b) specified financial transactions, (c) payment of taxes, (d) demand and refund, (e) pending proceedings, (f) completed proceedings, (g) other information under sub-rule (2), "within ninety days from the end of the month in which the information is received"; r.245(2) lets the Board add information from other authorities and treaty partners | egazette 2026/271092 (Income-tax Rules, 2026), sha256 `af51e6719516e015…`, Gazette p. 1759 | READ |
| 3 | Form No. 168 "[See rule 245] Annual Information Statement, Tax Year": Part A rows 1–6 (name, date of birth / incorporation, address, PAN, email, contact number); Part B, Sl. 1–7, the seven natures of r.245(1) — no columns, no layout of values | egazette 2026/271092, Gazette p. 2429 | READ |
| 4 | "You can download Annual Information Statement (AIS) in PDF, JSON, CSV file formats" (help Q8; FAQ Q-9) | incometax.gov.in `/iec/foportal/help/all-topics/e-filing-services/ais-annual-information-statement` and `/iec/foportal/ais-faq` (fetched 2026-12-04) | READ |
| 5 | AIS Part B: TDS/TCS (information code, description, value), SFT (SFT code, description, value), payment of taxes, other information; shows "both reported value and modified value" after feedback; TIS is the per-category aggregate, "value processed by system" and "value accepted by taxpayer / confirmed by source", the latter "used for pre-filling of return" (help Q2, Q4) | as row 4 | READ |
| 6 | "Annual Tax Statement (Form 26AS) available on TRACES portal displays only TDS/TCS related data"; other details are in the AIS (help Q5; FAQ Q-6 "From AY 2023-24 onwards") | as row 4 | READ |
| 7 | The offline utility downloads "Pre-Filled Data (JSON file)" from the e-filing portal and imports it | incometax.gov.in `/iec/foportal/help/offline-utility` | READ |
| 8 | Pre-fill JSON schema `PreFillSchemaJSON_V6.5.json` (draft 2019-09), top-level sections incl. `ais`, `form26as`, `insights` (e.g. `insights.intrstFrmSavingBank`, `form26as.tdsOnSalaries`, `tdsOnOthThanSals` with `tanOfDeductor`, `taxPayments`), integer amounts keyed by ITR schedule field (`ltryPzzlChrgblUs115BB`, `unExplainedMoneyUs69A` — 1961 sections) | incometax.gov.in `/iec/foportal/sites/default/files/2021-11/PreFillSchemaJSON_V6.5.zip`, sha256 `eeda9df2feae97d0…`, linked from `/iec/foportal/api-specifications` | READ (dated 2021-11; no later version linked from that page or `/downloads`) |
| 9 | getPrefill is an ERI API: an ERI registered with the e-filing platform, the taxpayer added as its client, OTP consent per fetch | `API_Prefill_v1.1.pdf`, 17-11-2021, sha256 `64aead2dce4b5dc3…` | READ |
| 10 | The AIS PDF is protected by a password of PAN and date of birth (case of the PAN differs between copies); the AIS JSON is opened in the department's AIS Utility with a password | taxmann.com, NSDL investor FAQ, taxguru (search summaries) | REPORTED — not relied on; to be seen on a real file (W-455a) |
| 11 | From TY 2026-27 TRACES' annual tax statement is "Form 168" | incometaxindia.gov.in page titles (403 to this terminal) | REPORTED |
| 12 | No published layout of the AIS JSON or CSV was found on incometax.gov.in's api-specifications or downloads pages | as rows 4, 8 | READ (absence, two pages) |

## W-455a — what the owner's own downloads show (structure only; files local, never committed)

Files (owner, 2026-12-04, FY 2025-26 = TY 2025-26 — not yet TY 2026-27): AIS JSON 199,596 bytes (sha256 `9611a9b8…`),
AIS PDF 5 pages (`1de1b123…`), TIS PDF 5 pages (`b6f8cee0…`), pre-filled JSON 8,571 bytes (`d0e34a65…`).

| # | Fact | Seen in | Status |
|---|---|---|---|
| 13 | The portal's Download dialog offers **AIS – PDF**, **AIS – JSON (for AIS Utility)** ("To use this JSON, download the AIS Utility") and the AIS Consolidated Feedback PDF; **no CSV** (row 4's "CSV" not offered) | owner's screenshot of the dialog, 2026-12-04 | READ |
| 14 | "The downloaded PDF will be password protected … the PAN (in lower case) and the date of birth … ddmmyyyy without any space" (settles row 10 for the PDF) | same dialog | READ |
| 15 | The AIS JSON is **not JSON**: one line of 65 base64 characters, 6.0 bits per character — an encoded, by all signs encrypted, payload for the AIS Utility | AIS JSON | READ (layout unknowable without the Utility's key) |
| 16 | The AIS PDF as handed in was re-saved without its password (Producer and Creator `PDFium`), with a text layer (22,854 characters) | AIS PDF | READ |
| 17 | AIS PDF layout: Part A (PAN, masked Aadhaar, name, date of birth, mobile, email, address); Part B1 TDS/TCS, B2 SFT, then "any other information" (citing r.114-I(2)), payment of taxes, demand and refund. Items grouped under a category heading (Salary, Dividend, Income distributed by business trust, Interest from savings bank, Interest from deposit, Sale / Purchase of securities and units of mutual fund(s)); each item a row `SR. NO. · INFORMATION CODE · INFORMATION DESCRIPTION · INFORMATION SOURCE · COUNT · AMOUNT` (source = name and TAN or the reporter's id), then a detail table whose columns depend on the code: TDS `QUARTER · DATE OF PAYMENT/CREDIT · AMOUNT PAID/CREDITED · TDS DEDUCTED · TDS DEPOSITED · STATUS`; SFT dividend `REPORTED ON · DIVIDEND AMOUNT · STATUS`; SFT interest `REPORTED ON · ACCOUNT NUMBER · ACCOUNT TYPE · INTEREST AMOUNT · STATUS`; securities `QUARTER · CLIENT ID · HOLDER FLAG · MARKET PURCHASE · MARKET SALES · STATUS` (mutual funds add `AMC NAME (CODE)`); Annexure II salary `EMPLOYMENT START DATE · EMPLOYMENT END DATE · GROSS SALARY U/S 17(1) · VALUE OF PERQUISITES U/S …`; refunds `FINANCIAL YEAR · MODE · NATURE OF REFUND · REFUND AMOUNT · DATE OF PAYMENT`. Status `Active` / `Inactive`. Codes seen: TDS-192, TDS-194, TDS-194LBA, SFT-015, SFT-016, SFT-17, SFT-18. No reported / modified pair is printed (no feedback given). Footer: "Annual Information Statement (AIS) Financial Year 2025-26", download id, generation date | AIS PDF | READ |
| 18 | TIS PDF: per category `PROCESSED BY SYSTEM · ACCEPTED BY TAXPAYER/CONFIRMED BY SOURCE`; its annexure per item `PART · INFORMATION DESCRIPTION · INFORMATION SOURCE · AMOUNT DESCRIPTION · REPORTED BY SOURCE · PROCESSED BY SYSTEM · ACCEPTED BY TAXPAYER/CONFIRMED BY SOURCE` | TIS PDF | READ |
| 19 | Pre-filled JSON: plain JSON, no password, 56 top-level keys matching row 8's schema plus later ones (`ScheduleESOP2526_Type`, `Form10IFA`); `ais` is null; `form26as.tdsOnSalaries` (employer TAN, income, TDS), `form26as.tdsOnOthThanSals` (TAN, `sectionCode`, gross, TDS), `form26as.taxPayments`, `insights.intrstFrmSavingBank` and `intrstFrmTermDeposit` (totals, no bank), dividend totals, `form24q` (the employer's salary return); amounts integers keyed by ITR field | pre-filled JSON | READ |

TY 2026-27 file (owner, 2026-12-05): AIS PDF, 2 pages (sha256 `b359aa81…`), re-saved without its password (`PDFium`), 5,366 characters of text.

| # | Fact | Seen in | Status |
|---|---|---|---|
| 20 | Titled "Annual Information Statement (AIS - Form 168) Tax Year (T.Y.) 2026-27" — the portal's AIS is r.245's Form No. 168 (rows 2, 3) | TY 2026-27 AIS PDF | READ |
| 21 | Same layout as TY 2025-26 (row 17): the same Part A / Part B headings and the same item and detail column headers; Part B's "other information" heading still cites "sub-rule (2) of rule 114-I", not r.245(2) | TY 2026-27 AIS PDF | READ |
| 22 | Information codes now name the 2025 Act and are long, structured strings that can wrap onto the next line: `TDS-392` ("Salary received (Section 392)"), `TDS-393(1)[Table: S.No. 7]` (dividend), `TDS-393(1)[Table: S.No. 4(ii)] & 393(2)[Table: S.No.6 …` (wrapped), `SFT-2518(Pur)` ("Purchase of mutual funds (SFT - 2518)") — so a code is passed through as it is printed and what it means is per-year data, never a Java constant | TY 2026-27 AIS PDF | READ |

**W-455a outcome (C2a):** the AIS JSON is encrypted for the Utility (row 15) and no CSV is offered (row 13); the AIS PDF
carries a line per item with code, source, count, amount and per-transaction detail (rows 17, 21), and is the legal
Form No. 168 (row 20); the user saves it without the password once, as the app already asks (`CertificateReading.java:58`).
**Owner, 2026-12-05: "AIS PDF as recommended".** The pre-filled JSON (row 19) is not read.

## W-455a2 — TRACES' annual tax statement on the owner's downloads (structure only; files local, never committed)

Files (owner, 2026-12-05): TY 2026-27 Text (6,260 bytes, 80 lines, sha256 `531fda6c…`) and PDF (9 pages, 3,467,407
bytes, `78f4ff64…`); an older Form 26AS PDF the owner kept (4 pages, `f91710ef…`, its year read as 2024-25).

| # | Fact | Seen in | Status |
|---|---|---|---|
| 23 | The e-filing menu offers "View ATS (TDS/TCS) up to AY 2026-27" and "View ATS (TDS/TCS) from TY 2026-27"; the owner reports both reach one page offering TY 2026-27 only | owner's screenshot and report, 2026-12-05 | READ (menu) / owner's report |
| 24 | The TY 2026-27 statement is titled "Annual Tax Statement" with "Tax Year" — **no form number is printed** (neither 26AS nor 168), so row 11's "Form 168" is not borne out by the file | TY 2026-27 Text and PDF | READ |
| 25 | The Text download is plain UTF-8, `^`-delimited, **no password**; the PDF is unencrypted (Producer `jsPDF 2.5.1`, made in the browser); the PDF footer reads "Data updated till 05-Dec-2026" | TY 2026-27 Text and PDF | READ |
| 26 | Parts I (TDS), III, V, VI (TCS), VII (refunds paid, "For other details refer AIS"), IX, X (a) defaults on processing, X (b) demands by the TDS AO, XI. Part I per deductor `S.No. ^ Name of Deductor ^ TAN of Deductor ^ PAN of Deductor ^ Total Amount Paid / Credited ^ Total Tax Deducted ^ Total TDS Deposited`, then per transaction `S.No. ^ Section Code ^ Transaction Date ^ Status of Booking ^ Date of Booking ^ Remarks ^ Amount Paid / Credited ^ Tax Deducted ^ TDS Deposited`; dates `dd-MMM-yyyy` | TY 2026-27 Text | READ |
| 27 | The **Section Code** in a transaction row is a four-digit code (seen: 1002, 1014, 1015, 1029); the PDF's legend maps each to the 2025 Act — e.g. 1002 → "392 Payment of Employees other than Government Employees", 1014 / 1015 → "393(1) [Table: Sl. No. 4(ii)]" interest / dividend from units of a business trust; the legend is in the PDF, not found in the Text file | TY 2026-27 Text and PDF | READ |
| 28 | Status of Booking legend: U Unmatched, M Matched, P Provisional, F Final, O Overbooked (with definitions); Remarks legend A, B, E, G, T, W; note b: credits in Parts I, II, IV and VI rest on the deductor's statement and "should be verified before claiming tax credit" | TY 2026-27 PDF; older 26AS PDF | READ |
| 29 | The older Form 26AS has Parts I – X (II, IV and VIII among them) where the TY 2026-27 statement has I, III, V, VI, VII, IX, X (a), X (b), XI — the layout changed with the year | older 26AS PDF | READ |
| 30 | The AIS PDF's note under Part B1 (TY 2025-26 and TY 2026-27): "Note - If there is variation between the TDS/TCS information as displayed in Form26AS on TRACES portal, and the TDS/TCS information as displ[ayed …] information displayed on TRACES portal for the purpose of filing of tax return and for other tax compliance purposes." — read cut at the extraction's line width; the AIS files were deleted at W-455a's close, so the middle is not copied | AIS PDFs (W-455a) | READ (partial) |

## W-455b build — exact headings copied from the owner's TY 2026-27 AIS PDF (2 pages, read 2026-12-05; headings only)

| # | Printed, exactly | Status |
|---|---|---|
| 31 | Part headings: "Part A - General Information"; "Part B1-Information relating to tax deducted or collected at source"; "Part B2-Information relating to specified financial transaction (SFT)"; "Part B7-Any other information in relation to sub-rule (2) of rule 114-I"; "Part B3-Information relating to payment of taxes"; "Part B4-Information relating to demand and refund" — printed in that order (B7 before B3); B5 and B6 not printed in this file. A banner "Annual Information Statement (Part B)" between dashes and "(All amount values are in INR)" precede Part B1 | READ |
| 32 | Part A prints labels in a row and values on the line below: "Permanent Account Number (PAN) Aadhaar Number Name of Assessee", then "Date of Birth Mobile Number E-mail Address", then "Address" — the PAN value sits under its label, not beside it | READ |
| 33 | Item table: "SR. NO. INFORMATION CODE INFORMATION DESCRIPTION INFORMATION SOURCE COUNT AMOUNT"; a category line ("Salary", "Dividend", "Income distributed by business trust", "Purchase of securities and units of mutual funds") precedes the first item of its kind; an item's code, description and source may wrap over several lines (a TDS-393 code over two, its source PAN onto its own line) | READ |
| 34 | Detail tables seen: TDS "SR. NO. QUARTER DATE OF PAYMENT/CREDIT AMOUNT PAID/CREDITED TDS DEDUCTED TDS DEPOSITED STATUS"; mutual funds "SR. NO. QUARTER CLIENT ID AMC NAME (CODE) HOLDER FLAG TOTAL PURCHASE AMOUNT TOTAL SALES VALUE STATUS"; refunds "SR. NO. FINANCIAL YEAR MODE NATURE OF REFUND REFUND AMOUNT DATE OF PAYMENT" (Part B4, under a category "Refund"). From TY 2025-26 (row 17): SFT dividend, SFT interest, securities. The Annexure II salary header is known only up to "VALUE OF PERQUISITES U/S" (row 17) — not in this file | READ |
| 35 | Part B3 tax payments header, wrapped over many lines: "SR. NO.", "FINANCIAL YEAR", "MAJOR HEAD", "MINOR HEAD", "TAX (A)", "SURCHARGE (B)", "EDUCATION CESS (C)", "OTHERS (D)", "TOTAL (A+B+C +D)", "BSR CODE", "DATE OF DEPOSIT", "CHALLAN SERIAL NUMBER", "CHALLAN IDENTIFICATION NUMBER"; a row's major and minor heads wrap ("Income Tax (Other than Companies)", "Self Assessment") | READ |
| 36 | An empty part prints its item header and "No Transactions Present" | READ |
| 37 | Page furniture: a footer "Annual Information Statement (AIS - Form 168) Tax Year (T.Y.) 2026-27", "Download ID : …" (it embeds the PAN), "Generation Date : …, Page n of m"; on a later page a block "PAN Name Tax Year (T.Y.)" with the PAN, the **name** and the year on the line below — so a reader must never keep text outside a table as a value or as unmapped text unless it looks like a data row | READ |
| 38 | The notes under B1 and B3 run over two or more lines and may continue on the next page ("However, from Financial Year 2025-26, details of Tax Payments are available only in …") | READ |

Unreachable: incometaxindia.gov.in (403: `/w/steps-to-access-ais-information-offline`, `/en/annual-information-statement`,
`/tax-services/process-annual-tax-statement-traces-form-26as-form-168`, `/w/rule-114-i`).
