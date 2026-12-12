# W-540 research 01: who is entitled to reshaping corporate actions (equity), and what the tax law says

Researched 2026-12-11 for the W-540 plan. Read-only on the repo. Every quotation below comes from a document downloaded in this session and read as pypdf text. Page numbers are the PDF's own. Downloads are in
`/private/tmp/claude-501/s/824743326166/scratchpad/w540-research/dl/`, with sha256 hashes in the appendix.

**Source classes.** These follow the owner's scheme.
- GAZETTE: an egazette.gov.in PDF.
- CONSOLIDATION: the thc.nic.in compiled text of the Income-tax Act, 1961. It is **not** a Gazette copy. The repo treats it as READ in `sources/2026-10-21-holding-period.md` and many rule `_note` fields, but under the strict Gazette rule it is not one.
- REGULATOR-PRIMARY: a SEBI circular. Some of these were read from a copy hosted by an exchange or depository, and the host is named each time.
- EXCHANGE/DEPOSITORY-PRIMARY: an NSE, NSE Clearing or NSDL document.
- ISSUER: a listed company's own filing. This class is not in the owner's list. It is used only for that company's own action, never for law.
- BROKER and SECONDARY: as the owner defines them.

**What the repo already held, checked first.**
- `docs/taxplanning-build/sources/2026-10-21-holding-period.md` has these clauses of s.2(42A) Explanation 1(i) (1961) and s.2(101)(c) (2025): (b) previous owner, (d) rights, (f) bonus and (g) demerger. It does **not** have clause (c), amalgamation.
- It also records the bonus-date gap, D-307: a bonus lot is dated by `allotment_date`.
- **Nothing in the repo held** s.49(2), (2C), (2D), s.47(vii) or (vid), s.2(22)(d) / s.2(40)(d), s.46A, or their 2025-Act equivalents. Searched `docs/taxplanning-build/sources/`, `docs/taxplanning-design/` and `backend/src/main/resources/rulepacks/`.
- `coverage.json:646` lists 1961 s.46A as `DEFERRED`.
- `docs/modules/corporate.md:117–156` describes how the app models a demerger today: a cost "price ratio" in per cent, worked with ITC 86.49:13.51.

---

## Q1. Ex-date and record date under T+2 and T+1

### 1a. The settlement cycles and when they changed

**Finding.** SEBI circular SEBI/HO/MRD2/DCAP/P/CIR/2021/628, 7 Sep 2021, "Introduction of T+1 rolling settlement on an optional basis":
- para 1: *"SEBI, vide circular no. SMD/POLICY/Cir-/03 dated February 6, 2003, shortened the settlement cycle from T+3 rolling settlement to T+2 w.e.f. April 01, 2003."*
- para 3: *"a Stock Exchange may choose to offer T+1 settlement cycle on any of the scrips, after giving an advance notice of at least one month"*
- para 8: *"The provisions of this circular shall come into force with effect from January 01, 2022."*

**Source.** REGULATOR-PRIMARY. The copy read is hosted by CDSL: https://www.cdslindia.com/downloads/Publications/Communique/Introduction%20of%20T%20plust%201%20rolling%20settlement%20on%20an%20optional%20basis.pdf, pp.1–2.

**Finding.** NSE circular NSE/CMTR/54992 (Ref 161/2022), 26 Dec 2022, "List of securities for T+1 settlement cycle in Equity Segment":
- *"all remaining securities as on January 25, 2023 settlement cycle … shall be transitioned to T+1 rolling settlement effective from January 27, 2023."*
- It cites the earlier phase circulars NSE/CMTR/51414 (23 Feb 2022) and NSE/CMTR/54622 (28 Nov 2022).

**Source.** EXCHANGE-PRIMARY, https://archives.nseindia.com/content/circulars/CMTR54992.pdf, p.1.

**Finding.** SEBI/HO/MIRSD/MIRSD-PoD/P/CIR/2025/57, 28 Apr 2025, para 3: *"With effect from January 27, 2023, settlement cycle has been reduced from T+2 to T+1 across all scrips in cash market."*

**Source.** REGULATOR-PRIMARY, read as Annexure 1 of NSE/INSP/67739, 29 Apr 2025: https://nsearchives.nseindia.com/content/circulars/INSP67739.pdf, p.2.

**Timeline.**

| Period | Settlement cycle | Source |
|---|---|---|
| 1-4-2003 to about 24-2-2022 | T+2 for every scrip | SEBI 2021/628 para 1 |
| Feb 2022 to 26-1-2023 | Phased: T+1 by scrip | NSE 54992. The phase lists 51414 and 54622 were **not read** |
| From 27-1-2023 | T+1 for all scrips | NSE 54992; SEBI 2025/57 |

### 1b. The rule that ex-date equals record date

**Not found as a rule.** I found no SEBI or exchange circular that says the ex-date shall be the record date.

What I tried:
- Six web searches across SEBI, NSE, BSE and NSE Clearing.
- The NSE Listing master circulars NSE/CML/2023/50 (30 Jun 2023) and NSE/CML/2023/51 (5 Jul 2023), searched in full for "ex-date": no hit.
- NSE "FAQs on Filing of Corporate Action as per SEBI (LODR) Regulations, 2015", updated 07/07/2026: no hit for "ex-date". It covers record dates only.
- A BSE notice page, which answered 403.
- Fetching NSE's corporate-actions API. This was blocked by the session's permission classifier and **not attempted another way**.

What exchange documents **do** show is the date pairs, case by case. The exchange sets the ex-date and the company sets the record date:

| Action | Record date (company) | Ex-date (NSE) | Settlement in force | Source |
|---|---|---|---|---|
| GAIL bonus 1:2 | *"the Company has fixed record date as September 07, 2022"* | *"Ex-Date : September 06, 2022"* | T+2 (GAIL is an F&O stock; it moved only on 27-1-2023) | NSE/FAOP/53495, 30 Aug 2022, p.1, EXCHANGE-PRIMARY, https://archives.nseindia.com/content/circulars/FAOP53495.pdf |
| Piramal Enterprises demerger 4:1 | *"September 1, 2022 has been fixed as the Demerger Record Date"* | 30 Aug 2022 (31 Aug 2022 was a market holiday) | T+2 | Record date: ISSUER, PEL letter of 18 Aug 2022, https://www.piramal.com/wp-content/uploads/2022/08/PEL_record_date_intimation_Reg_42_Final_signed.pdf, p.1. Ex-date: **SECONDARY only** (search summaries of the Zerodha bulletin and the ICICI note; the NSE circular was not found). The holiday is **not verified** from a primary source |
| ITC demerger (ITC Hotels 1:10) | *"fixed Record Date as January 06, 2025"* | *"Ex-date: January 06, 2025"* | T+1 | NSE/FAOP/65846 (Ref 168/2024), 27 Dec 2024, p.1, EXCHANGE-PRIMARY, https://nsearchives.nseindia.com/content/circulars/FAOP65846.pdf |

Other NSE F&O circulars give only an "Ex date & effective date", for example CANBK split 5:1 (15 May 2024, NSE/FAOP/61708) and WIPRO bonus 1:1 (3 Dec 2024, NSE/FAOP/65352).

**BROKER evidence (secondary).** Zerodha support: *"The ex-date and the record date for all the corporate actions are on the same day"* because *"all the instruments are moved to the T+1 settlement cycle."* Source: https://support.zerodha.com/category/console/corporate-actions/ca-others/articles/what-does-ex-date-and-record-date-mean, read via WebFetch, so the quote is as the fetch tool relayed it. Web-search summaries of other broker pages add that a trading or settlement holiday can make the two dates differ. This was **not confirmed** from a primary source.

### 1c. Whose holding counts, and at the end of which day

**Finding.** NSDL Master Circular for Issuers / R&T Agents, NSDL/CIR/II/27/2023, 2 Aug 2023:
- p.25: *"Solicit through your RTAs, the beneficial owners position (Benpos) as of the record date or one day prior to the beginning of the book closure period."*
- p.38: *"The Depository shall provide the details of the holdings in the accounts of the Clients/Clearing Members/Clearing Corporations electronically to the Issuer or its Registrar and Transfer Agent as of the relevant record date/book closure"*
- p.29: *"The securities balances lying in the accounts of the Clearing Members / Clearing Corporations / Intermediaries in respect of record dates falling on or after May 7, 2001 … will be eligible to receive corporate benefits"*

**Source.** DEPOSITORY-PRIMARY. The copy read is hosted by an RTA, https://www.skylinerta.com/pdf_file/60_1555913931_NSDL-MasterCircularforIssuersRTAgents-02.08.2023.pdf. nsdl.co.in answered with an expired TLS certificate, and nsdl.com gave a 404 for the Business Rules PDF.

**Finding.** The ITC filing (ISSUER) says the shares went to holders *"whose names were recorded in the Register of Members of ITC or in the Register of Beneficial Owners maintained by the Depositories as on the Record Date (i.e., January 6, 2025)"*. Source: https://nsearchives.nseindia.com/corporate/ITC_28012025004206_SE_COA_.pdf, p.3.

**Not found.** The exact "end of day" wording in the NSDL Business Rules or Bye-laws. That PDF could not be downloaded, as above. Search snippets quote "EOD of the record date", but those are SECONDARY.

**Meaning for the app.** Entitlement goes to whoever holds the shares in demat at the end of the record date. In both eras the ex-date is the exchange's published fact: R−1 trading day under T+2, and R under T+1 so far as the cases above show.
- Store `ex_date` and `record_date` as facts of the action, as the app already does.
- **Never derive one from the other with a Java rule.** That would break across the 2022–2023 phase-in, where the cycle changed scrip by scrip, and around holidays.

**Open points.**
1. No circular states the "ex = record" rule. Ask whether the owner accepts the NSE per-action circulars plus SEBI 2025/57 as evidence.
2. Read the NSE phase lists 51414 and 54622 if any held stock's actions fall between Feb 2022 and Jan 2023.
3. Settlement holidays as an exception: **not verified**.

---

## Q2. A buy the day before the ex-date, a sale on or after it

Nothing here is a new quotation. It is reasoning from Q1's sources, and is labelled as derived.

- **Under T+1.** A trade on day T settles on T+1 working day (SEBI 2025/57). A buy on the trading day before the ex-date settles on the ex-date, which is the record date, so the buyer holds at the end of R and is entitled. A sale on the ex-date settles on R+1, so the seller still holds at the end of R and stays entitled.
  - ITC example: buy on Fri 3 Jan 2025, settled Mon 6 Jan, entitled. Sell on 6 Jan, settled 7 Jan, the seller entitled. **Derived. The 3 to 6 Jan settlement date was not checked against the NSE Clearing settlement calendar.**
- **Under T+2.** GAIL example: a buy on 5 Sep 2022 settles 7 Sep, the record date, so it is entitled. A sale on the ex-date, 6 Sep, settles 8 Sep, so the seller is entitled. **Derived.**
- **Shares in transit at the clearing corporation on R.** The benefit still flows, per NSDL p.29. How a clearing corporation passes it to the end client is **not researched**.
- **BROKER.** Kotak Neo support (via WebFetch) states it only for rights: *"you will be eligible for rights entitlements if you sell shares on the ex-date"* because *"it will be debited from your demat account on Ex-Date + 1"*. Source: https://www.kotakneo.com/support/will-i-be-eligible-for-the-benefits-of-corporate-actions-in-stocks-that-i-have-sold-on-the-ex-date/.

**Meaning for the app.** The test is **a lot bought before the ex-date and still held at the start of the ex-date**. In trade-date terms:
- a lot with trade date < ex-date is entitled;
- a sale with trade date ≥ ex-date does not reduce the entitled quantity.

This is a fact-based test on trade dates and the exchange's ex-date. It holds in both settlement eras because the exchange's ex-date already absorbs the cycle.

The current code tests "lots dated strictly before R", the record date (`PortfolioRepository:29`, as quoted in a D-row at `docs/taxplanning-build/DECISIONS.md:424`). Under T+2 that is **wrong by one day**: a lot bought on R−1, which is the ex-date, has trade date < R but is **not** entitled. Verify this against the code. I did not re-read `PortfolioRepository` in this session.

**Open points.**
1. A sale on the ex-date followed by a buy-back the same day, and BTST (buy today, sell tomorrow): not covered.
2. Auction or short-delivery cases: not researched.

---

## Q3. Bonus: allotment, credit and trading; fractions

**Finding: from 1 Oct 2024.** SEBI circular CIR/CFD/PoD/2024/122, 16 Sep 2024, "Enabling T+2 trading of Bonus shares where T is the record date":
- para 2(ii): *"The Issuer while fixing and intimating the record date (T day) … shall also take on record deemed date of allotment on next working date of record date (T+1 day)."*
- para 2(iv): credit to depositories *"latest by 12 P.M. of next working day of the record date (i.e. T+1 day)"*
- para 2(vi): *"The shares allotted pursuant to the bonus issue shall be made available for trading on the next working date of allotment (T+2 day)."*
- para 2(vii): credit is now *"directly in permanent ISIN (existing ISIN)"*
- para 4: *"applicable for all bonus issues announced on or after October 01, 2024."*

**Source.** REGULATOR-PRIMARY. The copy read is hosted by NSE, https://nsearchives.nseindia.com/web/sites/default/files/inline-files/SEBI_Circular_16092024_0.pdf, pp.1–2. The same text is Chapter 14 of the SEBI ICDR Master Circular as last updated 9 Feb 2026 (index, p.3).

**Finding: before that.** ICDR regulation 295(1), as SEBI's master circular restates it in its fine table:
- *"Delay in completion of a bonus issue: (i) Within 15 days from the date of approval of the issue by its board of directors – in cases where shareholders' approval for capitalization of profits or reserves for making the bonus issue is not required. (ii) Within 2 months from the date of the meeting of its board of directors wherein the decision to announce bonus issue was taken subject to shareholders' approval"*
- Fine: *"₹20,000 per day"*.

**Source.** REGULATOR-PRIMARY, SEBI Master Circular for ICDR, issued 21 Jun 2023 and last updated 9 Feb 2026, https://www.sebi.gov.in/sebi_data/attachdocs/feb-2026/1770636136785.pdf, p.6.

The **Gazette text of ICDR reg. 295 was not read**. Before Oct 2024, credit went first to a temporary ISIN, later moved to the existing one. NSDL MC p.30: shares are credited *"under a new temporary ISIN which shall be frozen by the depositories. Upon receipt of the final listing/ trading permission … the same would get credited in the pre-existing ISIN"*, citing NSDL/CIR/II/23/2012 and 27/2012.

**Finding: fractions in a bonus or a demerger credited by NSDL.** NSDL MC p.27: *"In case of entitlements resulting into fractions, the integer entitlements would be credited to the beneficiary accounts and the fractional entitlements would be reported to the Issuer/R & T Agent."* Also: *"securities held in pending demat status as on record date will not be entitled for bonus entitlements."*

**Source.** DEPOSITORY-PRIMARY (RTA-hosted copy), p.27.

**Finding: fractions in a scheme of arrangement (merger or demerger).** SEBI Master Circular SEBI/HO/CFD/POD-2/P/CIR/2023/93, 20 Jun 2023, Part I-D para 1: *"The fractional entitlements, if any, shall be aggregated and held by the trust, nominated by the Board in that behalf, who shall sell such shares in the market at such price, within a period of 90 days from the date of allotment of shares, as per the draft scheme submitted to SEBI."* Footnote 18 sources it to SEBI circular SEBI/HO/CFD/DIL2/CIR/P/2021/0000000657, 16 Nov 2021.

**Source.** REGULATOR-PRIMARY. The copy read is hosted by NSE, https://nsearchives.nseindia.com/s3fs-public/inline-files/Master%20Circular%20on%20Scheme%20of%20Arrangement_2.pdf, p.15.

**Not found.**
- What an issuer must do with **bonus, split or consolidation** fractions outside a scheme. The Companies Act, 2013 was not searched in the Gazette, and SEBI ICDR reg. 293–295 Gazette text was not read.
- The income-tax treatment of **cash received for fractions**: no specific provision found in either Act's text that was read.

**Meaning for the app.**
- A bonus lot's acquisition date is the allotment date. This is already D-307.
- From Oct 2024, allotment is record date + 1 working day, so an ex-date-dated lot is one day early. Keep `allotment_date` as a fact and never compute it: the T+1 rule applies only to issues announced on or after 1-10-2024, and older ones vary.
- The credited quantity is an integer: floor(held × ratio). Any fraction becomes a later **cash event** (merger trust sale), or is unknown (bonus). Model "cash in lieu of fractions" as its own fact with its own date, not a fractional lot.

**Open points.**
1. Bonus fractions handling: needs the issuer's letter per case.
2. Tax on fraction cash: NOT FOUND. It needs a Gazette search, or an owner ruling that it is a transfer of the fractional entitlement.

---

## Q4. Does a split or consolidation change the ISIN?

**Finding.** NSDL MC p.44: *"Issuers/R&T Agents shall upload DN details in the new ISIN of the company that has sub-divided/consolidated the face value of equity shares two days prior to the execution of corporate action."* p.27 lists ACA (automatic corporate action) uses as *"conversion of non pari-passu ISIN to pari-passu ISIN, sub-division of shares, demergers, amalgamations etc."*

**Source.** DEPOSITORY-PRIMARY (RTA-hosted copy of NSDL/CIR/II/27/2023), pp.27, 44.

**Contrast.** A bonus keeps the existing ISIN: SEBI 2024/122 para 2(vii) from Oct 2024, and the temporary-ISIN path before that (NSDL p.30). Search snippets of company filings, for example "new ISIN INE150C01029 for Equity Share Sub-Division", agree. These are SECONDARY and not relied on.

**Meaning for the app.** A split or consolidation **changes the ISIN**; a bonus does not. If W-540 or the ISIN work (m1.27) keys lots by ISIN, a split must carry `from_isin` → `to_isin` as facts of the action. Broker files from before and after the split will name different ISINs for the same holding.

**Open points.**
1. Whether the trading symbol changes: it normally does not. Not researched.
2. CDSL's equivalent circular: not read.

---

## Q5. Demerger: timeline, cost split, holding period

### Timeline (worked case, ITC to ITC Hotels)

| Step | Date | Source |
|---|---|---|
| NCLT sanction | 4 Oct 2024 | ITC COA letter p.3 (ISSUER) |
| Scheme effective | *"effective from 1st January, 2025"* | ITC COA p.3 (ISSUER) |
| Record date = ex-date; special pre-open session for ITC | 6 Jan 2025 | NSE/FAOP/65846; NSE/CMTR/65845 (Ref 174/2024), p.1: *"Special Pre-Open Session (SPOS) shall be conducted for ITC Limited (ITC) - in Capital Market segment on January 06, 2025"* (EXCHANGE-PRIMARY) |
| Listing of ITC Hotels | *"further admitted to dealings … with effect from January 29, 2025"*; ISIN INE379A01028; series *"BE - Trade for Trade"* | NSE/CML/66311 (Ref 0160/2025), 27 Jan 2025, pp.1–2. EXCHANGE-PRIMARY, but read from a broker-hosted copy: https://www.steelcitynettrade.com/Circulars/Listing%20of%20Equity%20Shares%20of%20ITC%20Hotels%20Limited%20pursuant%20to%20the%20Scheme%20of%20Arrangement.pdf |
| Cost apportionment published | 27 Jan 2025, revised 28 Jan 2025: ITC 86.49 %, ITC Hotels 13.51 % | ITC COA, https://nsearchives.nseindia.com/corporate/ITC_28012025004206_SE_COA_.pdf, pp.1, 3 (ISSUER) |

**Not found.** A SEBI-mandated maximum time from record date to listing of the resulting company. The SEBI scheme master circular 2023/93 was searched for "record date", and for "within 30 / 45 / 60 days" outside SEBI's own processing times: nothing found.

### Cost of acquisition

**1961 Act.** CONSOLIDATION, thc.nic.in "Income Tax Act 1961_.pdf", p.275. Footnote 4: *"Ins. by Act 27 of 1999, s. 35 (w.e.f. 1-4-2000)"*, so Finance Act 1999, which was **not read in the Gazette**.
- s.49(2C): *"The cost of acquisition of the shares in the resulting company shall be the amount which bears to the cost of acquisition of shares held by the assessee in the demerged company the same proportion as the net book value of the assets transferred in a demerger bears to the net worth of the demerged company immediately before such demerger."*
- s.49(2D): *"The cost of acquisition of the original shares held by the shareholder in the demerged company shall be deemed to have been reduced by the amount as so arrived at under sub-section (2C)."*
- Explanation: *"'net worth' shall mean the aggregate of the paid up share capital and general reserves as appearing in the books of account of the demerged company immediately before the demerger."*

**2025 Act.** GAZETTE, egazette 2025/265620, s.73(1) Table, pp.118 and 121:
- Sl. 14, *"Shares in the resulting company as a result of demerger"*: *"X = A x B / C, where X = cost of acquisition of shares in the resulting company; A = cost of acquisition of shares in demerged company; B = net book value of assets transferred in demerger; and C = net worth of demerged company immediately before demerger."*
- Sl. 15, *"Original shares held by the shareholder in the demerged company"*: *"The cost of acquisition of such original shares as reduced by the amount so arrived at under serial number 14."*

**Not a transfer.**
- 1961 s.47(vid) (CONSOLIDATION, p.266): *"any transfer or issue of shares by the resulting company, in a scheme of demerger to the shareholders of the demerged company if the transfer or issue is made in consideration of demerger of the undertaking"*.
- 2025 s.70(1)(k) (GAZETTE, p.110) uses the same words.

**Not a dividend.**
- 1961 s.2(22) long line (v) (CONSOLIDATION, p.40): *"any distribution of shares pursuant to a demerger by the resulting company to the shareholders of the demerged company (whether or not there is a reduction of capital in the demerged company)"*.
- 2025 s.2(40) exclusion (iv) (GAZETTE, p.11) is identical.

### Holding period

- 1961 Explanation 1(i)(g) to s.2(42A) (CONSOLIDATION, p.50), already in the repo: *"there shall be included the period for which the share or shares held in the demerged company were held by the assessee"*.
- 2025 s.2(101)(c)(B)(III) (GAZETTE, p.20) is the same.
- ITC's filing also cites Expl. 1(i)(g) and s.47(vid) (ISSUER, p.3).

**Meaning for the app.**
- The split percentage, B/C, is a **per-action fact the company publishes**, not law. The app's existing "price ratio" field (`corporate.md:118–122`) is the right shape. Its value should be the issuer's number with the issuer's document cited.
- The law fixes only the formula: rule data, s.49(2C)/(2D), and s.73 Sl. 14/15.
- A demerged lot keeps the parent lot's acquisition date. The code already does this (`CorporateActionService:571` per the holding-period doc).
- The new shares are credited after the record date and trade only from listing (29 Jan 2025 for ITC Hotels). A broker file may show the shares in holdings with no trade until then.

**Open points.**
1. Read Finance Act 1999 s.35 in the Gazette to replace the consolidation for (2C)/(2D). The 1999 volume is DjVu on Commons, per the acts-volumes-commons memory note.
2. Check amendments to s.49(2C) and (2D) in 2019–2026 by the act-chain method. Not done this session.
3. Find the T+2-era Piramal ex-date in a primary source.

---

## Q6. Merger or amalgamation: swap, fractions, tax

**Not a transfer.**
- 1961 s.47(vii) (CONSOLIDATION, p.266): *"any transfer by a shareholder, in a scheme of amalgamation, of a capital asset being a share or shares held by him in the amalgamating company, if— (a) the transfer is made in consideration of the allotment to him of any share or shares in the amalgamated company except where the shareholder itself is the amalgamated company, and (b) the amalgamated company is an Indian company"*.
- 2025 s.70(1)(f) (GAZETTE, p.109) has the same conditions: *"(i) the transfer is made in consideration of allotment to him of any share or shares in the amalgamated company except when the shareholder itself is the amalgamated company; and (ii) the amalgamated company is an Indian company"*.

**Cost.** This is **s.49(2), not s.49(1)** as the task text said.
- 1961 s.49(2) (CONSOLIDATION, p.274): *"Where the capital asset being a share or shares in an amalgamated company which is an Indian company became the property of the assessee in consideration of a transfer referred to in clause (vii) of section 47, the cost of acquisition of the asset shall be deemed to be the cost of acquisition to him of the share or shares in the amalgamating company."*
- 2025 s.73(1) Table Sl. 2 (GAZETTE, p.119): *"The cost of acquisition to him of the share or the shares in the amalgamating company."*
- s.49(1) covers gift, will, inheritance and the like. It is the cost rule for the s.47 modes listed in 2025 s.73(1) Sl. 1(f), which **excludes** 70(1)(f).

**Holding period.** This is not yet in the repo's holding-period doc.
- 1961 Expl. 1(i)(c) to s.2(42A) (CONSOLIDATION, p.50): *"in the case of a capital asset being a share or shares in an Indian company, which becomes the property of the assessee in consideration of a transfer referred to in clause (vii) of section 47, there shall be included the period for which the share or shares in the amalgamating company were held by the assessee"*.
- 2025 s.2(101)(c)(B)(II) (GAZETTE, p.20) is the same.

**Swap ratio and fractions.** The swap ratio is in each scheme. Fractions go to a trust that sells within 90 days of allotment (SEBI MC 2023/93 Part I-D, quoted in Q3), from 16 Nov 2021. Before that, a trust was required but there was no 90-day limit. The pre-2021 circular CFD/DIL3/CIR/2017/21 was **not read**.

**Tax on fraction cash: NOT FOUND.** s.47(vii) covers only shares allotted. Whether the cash for fractions is a taxable transfer of the fractional part, and how cost is apportioned to it, is not stated in the text read.

**Meaning for the app.**
- A merger is: the old lots become new-company lots at the same total cost (s.49(2)) and keep the old dates (Expl. 1(i)(c)). The quantity is floor(held × ratio), with ratio as new:held as the app already reads it.
- The fraction becomes a separate later cash event.
- The conditions (Indian company; shareholder not the amalgamated company) are law. The "is it an Indian company" fact belongs to the action.

**Open points.**
1. Tax on cash in lieu of fractions.
2. A merger where shareholders also get cash or other securities: s.47(vii) then does not cover the whole consideration. Not researched.
3. Amendments to s.47(vii) and s.49(2) in 2019–2026: act-chain not done.

---

## Q7. Capital reduction with a cash payout

**Dividend part.**
- 1961 s.2(22)(d) (CONSOLIDATION, p.39): *"any distribution to its shareholders by a company on the reduction of its capital, to the extent to which the company possesses accumulated profits which arose after the end of the previous year ending next before the 1st day of April, 1933, whether such accumulated profits have been capitalised or not"*.
- 2025 s.2(40)(d) (GAZETTE, p.11): *"any distribution to its shareholders by a company on the reduction of its capital, to the extent to which the company possesses accumulated profits, whether capitalised or not"*.
- 2025 long line (i) (p.11) excludes a (c) or (d) distribution *"in respect of any share issued for full cash consideration, where the holder of the share is not entitled in the event of liquidation to participate in the surplus assets"*.

**Capital-gains part.**
- 1961 s.2(47)(ii) (CONSOLIDATION, p.53): transfer includes *"the extinguishment of any rights therein"*.
- That a capital reduction is such a transfer, and that the dividend part is taken out of the consideration, comes from case law (Kartikeya V. Sarabhai, Supreme Court). That is **not a Gazette fact** and was **not read**.
- **NOT FOUND**: any section of either Act's text, as read, that reduces the consideration for a capital reduction by the s.2(22)(d) dividend. Compare liquidation, where s.46(2) does it in 1961 and s.68(2)(a) in the 2025 Act (GAZETTE, p.108): *"as reduced by the amount assessed as dividend within the meaning of section 2(40)(c)"*. That limb names only (c), liquidation, not (d).

**s.46A and buyback are not capital reduction.** For W-540's BAJAJ case:
- F(No.2)A 2024 (GAZETTE, egazette 2024/256436, Act 15 of 2024, assent 16 Aug 2024), s.3(a), p.17, inserts s.2(22)(f) w.e.f. 1-10-2024: *"any payment by a company on purchase of its own shares from a shareholder in accordance with the provisions of section 68 of the Companies Act, 2013"*.
- The same Act, s.18, p.22, adds a proviso to s.46A: *"where the shareholder receives any consideration of the nature referred to in sub-clause (f) of clause (22) of section 2 from any company, in respect of any buy-back of shares, that takes place on or after the 1st day of October, 2024, then for the purposes of this section, the value of consideration received by the shareholder shall be deemed to be nil."*
- 2025 Act equivalents: s.2(40)(f) and s.69(1)–(2) (GAZETTE, p.109): *"the value of such consideration shall be deemed to be nil"*.
- So the BAJAJ AUTO buyback of Mar 2024 falls **before** 1-10-2024. Under the pre-amendment 1961 s.10(34A) and s.115QA, the company paid the tax and the holder was exempt. Those sections were **not read this session**: this is an open point, not a finding.

**s.55.** Not read for capital reduction. NOT FOUND as a specific provision.

**Meaning for the app.**
- Model a capital reduction with payout as a cash event on a lot.
  - Fact: the amount per share. Fact: the dividend part per share, which only the company can say and which comes from its accumulated-profits disclosure.
  - Rule data: which s.2(22)(d) / 2(40)(d) applies.
  - The capital-gains computation for the rest needs an owner ruling, because the statute text read does not state it.
- A buyback is a different event type. Its tax depends on the date, before or on/after 1-10-2024, and that is versioned rule data.

**Open points.**
1. Owner ruling, or a Gazette search, on how to compute the capital gain on a capital reduction.
2. Read 1961 s.10(34A) and s.115QA for buybacks before Oct 2024, which affects W-540's BAJAJ case.
3. Amendments to s.2(22)(d) in 2019–2026 were not checked.

---

## Appendix: files read (sha256)

| File | Source | sha256 |
|---|---|---|
| 2025-265620.pdf | egazette 2025/265620, Income-tax Act, 2025 | 7acfb16fd7f3db8b4f85fc532b6d6924478ef86fa2e5b7683d282f8825f8017c |
| 2024-256436.pdf | egazette 2024/256436, Finance (No. 2) Act, 2024 | 16bf85c2bd66af15ba709816a8fd00501a9092e21ae3c9576537a435825ac73a |
| thc-1961.pdf | thc.nic.in consolidation (not Gazette) | f008674f055d3002b8b7bf7b77869977741f53e6a96fae6dca272fd93706a4fd |
| sebi-bonus-2024-122.pdf | SEBI CIR/CFD/PoD/2024/122 | 6d01a3cc74df510c7348cd9232a7d0226b5c5d9c3e335133491e7c4107d35a66 |
| sebi-t1-2021-628.pdf | SEBI 2021/628 | 1b1a1655835e1927afd0b91a5905f179230cea6c1002515728361e03fcdc6410 |
| nse-CMTR54992.pdf | NSE 161/2022 | 7ff6916fc7a7e3e66373edc002ddd044276baf2e3d72d0d37369232856eaf2cc |
| FAOP65846.pdf | NSE ITC demerger F&O | d28513e1820f58c2860bda04f4691efc0977fadfcb9030ba66f5b692fa4b861a |
| FAOP53495.pdf | NSE GAIL bonus F&O | 48f34e75e08c13ec76d4516c0a4954e4757e4fa1c81bdc033bc70f93f160589a |
| FAOP61708.pdf | NSE CANBK split F&O | 72bcda311cb715d9cc16e545438cc9e45646465baa3d098a7c652cef137acf93 |
| FAOP65352.pdf | NSE WIPRO bonus F&O | 34757c7288a5a4b0e3c800b279c2345280e913140384982df4bebe3d46037ffc |
| sebi-scheme-mc-2023-93.pdf | SEBI MC on schemes | 99f669b0bd6792197638abfb8ef6a35c21218c250ad78dc6ed1888711508f7e1 |
| nsdl-mc-issuers-2023-08-02.pdf | NSDL/CIR/II/27/2023 (RTA-hosted) | 982613ef730f676addb4fe0071fcb00b21162ef1c0f34eade39cd10dd53866c3 |
| itc-coa-2025.pdf | ITC cost apportionment (ISSUER) | 35876be34912999e3bede35c78665f9859f5c6fce0189466d499175ea3f15ea0 |
| pel-record-2022.pdf | PEL record date (ISSUER) | b6ff4dd9a28a124d73b2689d6e0c80c26dcd720888d62b234902702c32bb654f |
| sebi-icdr-mc-2026.pdf | SEBI ICDR MC (updated 9-2-2026) | 1f6763cdb3a30061802e117d5615ec16a2e97d25dfe0c09a3144f449bc1d7ce0 |
| nse-ca-faq-2026.pdf | NSE CA FAQ 07/07/2026 | 70a71e870c4ce6efbc7ae54d5dc130b2a8da5bf393441335e0cfcb2a92bacf0a |

Also read but not hashed above:
- `CMTR65845.pdf` (NSE ITC special pre-open session)
- `nse-itchotels-listing.pdf` (NSE/CML/66311, broker-hosted copy)
- `INSP67739.pdf` (SEBI 2025/57)
- NSE Listing master circulars `nse-CML50.pdf` and `nse-listing-2023-07-05.pdf`
