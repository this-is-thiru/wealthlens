# CAMS / KFintech detailed CAS — the layout read (W-587, D-1522)

Read on 2026-12-22 from one owner-supplied statement (12 pages, period 01-Jan-1990 to 22-Dec-2026), kept outside the repo. Personal
details were masked before reading; this file holds none. One sample from one investor: another may differ.

**Request:** camsonline.com, consolidated account statement, type *Detailed*, a specific period, zero-balance folios included. The PDF
arrives locked with the password chosen on the form. The `01-Jan-1990` start was accepted, though a guide speaks of 365 days.

**What it covers:** mutual funds only, of both registrars. A demat-held fund is included, marked `(Demat)`. The statement's own text
says it does not reflect other demat holdings. No broker name was seen; some rows carry an advisor code.

**Order of the text (as pypdf extracts it)**
1. A header, repeated on every page: a statement code, `Consolidated Account Statement`, `<from> To <to>`, `Page n of m`.
2. On page 1: email, name, address, mobile, the notice, then `PORTFOLIO SUMMARY` (fund house, cost value, market value).
3. Per fund house its name, then per scheme: a `PAN: … PAN: OK` line; `<scheme code>-<scheme name> (Demat) - ISIN: <isin>(Advisor: <code>)
   Registrar : CAMS` or `KFINTECH` (the registrar may fall on the next line); `Folio No: <n> / <n>`; the holder; nominees;
   `Opening Unit Balance:`; the rows; `NAV on … Market Value on …`; load text; `Closing Unit Balance: … Total Cost Value: …`.

**Rows**
- Transaction: `dd-MMM-yyyy  amount  price+units+description  balance`. Price and units come out joined (`99.999999.999Purchase`). The
  change in the unit balance gives the units, which splits them; price × units then agreed with the amount to within ₹1 or 0.2 %.
- Redemption: amount and units in parentheses. Three redemptions had no balance on their first line ("Directly credited to your Bank
  account …"), so a reader must take a row that continues.
- Charge: `dd-MMM-yyyy  amount *** Stamp Duty ***` or `*** STT Paid ***`, a row of its own after the transaction.
- A scheme's rows run across a page break, with the header repeated between them.
- Descriptions vary by fund house: `Purchase`, `Additional Purchase`, `New Purchase`, `Net Purchase via Online`, `Purchase Online`,
  `Systematic Investment (n)`, `Sys. Investment (n/n)`, `SIP Purchase Instalment No - n`, `Redemption , less STT`,
  `Redemption less TDS, STT`. No switch, dividend or bonus row was in the sample.

**Checks that held:** 25 schemes (23 ISINs), 196 transactions, 10 of them redemptions; every opening balance zero; for every scheme
opening + movements = closing.

**Left for a plan:** what `BrokerName` a folio held outside a broker is filed under; matching a row to a trade already recorded, so
none is counted twice; reading the layout with the iText version the build has; switch, dividend and bonus rows, from a sample that has them.
