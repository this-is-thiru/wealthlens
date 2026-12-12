# W-540 research 05: mutual fund and bond events (2026-12-11)

READ-ONLY research. Every quote below was read this session in the copy named. Page numbers are the PDF's own.
Copies were fetched on 2026-12-11 into `scratchpad/w540-research/dl05/` and their text extracted with pypdf 6.14.0.

| Copy | sha256 (first 16) | Class |
|---|---|---|
| thc.nic.in Income-tax Act 1961 consolidation (8,812,268 B, current to Act 7 of 2019) | `f008674f055d3002` (same as the repo's notes) | GAZETTE-equivalent consolidation (official court site; the repo's notes use it) |
| Finance Act, 2020 (No. 12 of 2020), egazette `2020/218938` | `2608fdf5eabdb4d1` | GAZETTE |
| Income-tax Act, 2025, egazette `2025/265620` | `7acfb16fd7f3db8b` | GAZETTE |
| Finance Act, 2026, egazette `2026/271439` | `f01136356e61b253` | GAZETTE |
| SEBI circular SEBI/HO/IMD/DF2/CIR/P/2018/160, 28-12-2018, sebi.gov.in `attachdocs/dec-2018/1545995832816.pdf` | `34f3da0fdccbebf4` | REGULATOR-PRIMARY |
| SEBI circular CIR/IMD/DF/21/2012, 13-09-2012, sebi.gov.in `attachdocs/1347547815927.pdf` | `daa411aa3f80e8a9` | REGULATOR-PRIMARY |
| SEBI Master Circular for MFs SEBI/HO/IMD/IMD-PoD-1/P/CIR/2024/90, 27-06-2024 — copy hosted by Taurus MF | `6eb207dcead73586` | REGULATOR document, **secondary host** (not fetched from sebi.gov.in) |
| SEBI Master Circular for MFs HO/24/13/11(1)2026-IMD-POD-1/I/7602/2026, 20-03-2026 — copy hosted by ricago.com | `6402ffa74560ab58` | REGULATOR document, **secondary host** |
| SEBI (Mutual Funds) Regulations, 2026, consolidated "Amended upto July 7, 2026", sebi.gov.in `attachdocs/jul-2026/1783933012694.pdf` | `a97a3ceea66b51fb` | REGULATOR-PRIMARY (consolidation; Gazette copy not fetched) |
| SEBI (Issue and Listing of Non-Convertible Securities) Regulations, 2021, Gazette Part III s.4, sebi.gov.in `attachdocs/aug-2021/1628592197017.pdf` | `89fd292dd4717101` | GAZETTE (as published; later amendments not read) |
| BSE notices 20261016-50 and 20260916-11 | `98e8edaf596cc302`, `7c874a9dab74865d` | EXCHANGE-PRIMARY |
| HDFC MF addendum "Applicability of stamp duty", 30-06-2020 | `c1b7866531cf0d47` | BROKER (AMC document) |
| RBI press release 2026-2027/1649, 04-12-2026 (prid=64127), via WebFetch (paraphrased by the fetch tool; short quotes only) | — | REGULATOR-PRIMARY (read through a summariser) |

Repo notes reused, not re-researched: `docs/taxplanning-build/sources/2026-11-29-fund-classification.md` (equity-oriented fund,
Specified Mutual Fund), `2026-11-29-bonds-and-debentures.md` (B1–B8), `2026-11-29-sovereign-gold-bond.md` (G1–G8),
`2026-10-22-unit-income.md` (U1–U11), `2026-10-16-other-sources.md` (s.57 / s.93), `2026-10-28-statutory-charge-rates.md`
(stamp duty rows 4–6, 13), `2026-10-21-holding-period.md`, `2026-11-01-land-sale-provisions.md` row 30 (FA 2020 s.25).

---

## 1. IDCW reinvestment — units at NAV, date of acquisition, tax of the IDCW

**Q1a. What is an IDCW and what are its options?**

Finding:
- Master Circular 2024 ch.11, cl.11.1, p.261: *"All the existing (i.e. schemes as on October 05, 2020) and proposed Schemes of
  Mutual Funds shall name / rename the Dividend option(s) in the following manner: Dividend Payout — Payout of Income
  Distribution cum capital withdrawal option; Dividend Re-investment — Reinvestment of Income Distribution cum capital
  withdrawal option; Dividend Transfer Plan — Transfer of Income Distribution cum capital withdrawal plan"*; fn 403: *"SEBI
  Circular No. SEBI/HO/IMD/DF3/CIR/P/2020/194 dated October 05, 2020"*.
- Same, cl.11.6.1.2, p.262: *"Record date shall be the date which will be considered for the purpose of determining the
  eligibility of investors … The NAV shall be adjusted to the extent of dividend distribution and statutory levy, if
  applicable, at the close of business hours on record date."*
- Same, cl.10.6.1, p.258: *"AMC(s) shall not charge entry and/or exit load on bonus units and units allotted on reinvestment
  of dividend."*
- MF Regulations 2026 reg.45, p.37: *"The asset management company may declare Income Distribution cum Capital Withdrawal for
  mutual fund schemes in accordance with the offer document and subject to such guidelines as may be specified by the Board"*;
  reg.34 (p.32) lists *"Income Distribution cum Capital Withdrawal reinvestment"* among the transactions on the consolidated
  account statement.

Source: REGULATOR (Master Circular 2024, secondary host); REGULATOR-PRIMARY (MF Regs 2026).

**Q1b. At what NAV and on what date are reinvestment units allotted?**

Finding: **NOT FOUND in a regulator text.** Neither master circular (2024, 2026) nor the 2026 Regulations states the
NAV or the allotment date for reinvestment units. A web search summary (SECONDARY) reports that SIDs state *ex-IDCW NAV on
the record date*, and one fund notice says allotment is the business day after the record date — not read in the documents
themselves. The SID of each scheme is where this lives.

**Q1c. Date of acquisition of reinvested units.**

Finding: no clause of s.2(42A) Explanation 1 / s.2(101) names reinvestment units (the clauses read in the holding-period note,
rows 4 and 8, cover gifts, rights, bonus, demerger and the MF clauses below). **Reading, not text:** each reinvestment is a
separate acquisition, held from its own allotment, with cost = the amount reinvested (s.48 "cost of acquisition"; no deeming
provision found). Open: no Gazette text confirms the cost; it follows from the general rule.

**Q1d. Tax of the IDCW.**

Finding (GAZETTE):
- Before 1-4-2020: 1961 s.10(35)(a), thc p.105: income *"received in respect of the units of a Mutual Fund specified under clause
  (23D)"* is exempt; distribution tax charged on the fund under s.115R(2), thc p.501: *"any amount of income distributed by the
  specified company or a Mutual Fund to its unit holders shall be chargeable to tax and such specified company or Mutual Fund
  shall be liable to pay additional income-tax"*.
- FA 2020, the s.10 amendment (its section number not captured), item (f), p.17: in clause (35) a proviso *"Provided further that nothing contained in this clause
  shall apply to any income in respect of units received on or after the 1st day of April, 2020;"*; s.60, p.36: s.115R(2) gets
  *"on or before the 31st day of March, 2020"* w.e.f. 1-4-2021. (Section number of the s.10 amendment not captured — the text is
  on p.17.)
- From 1-4-2020 the income is charged under other sources by the residual s.56(1) / 2025 s.92(1) (repo `2026-10-22-unit-income.md`,
  U1–U5, conclusion).
- Deductions: FA 2020 s.30(b), p.25 (w.e.f. 1-4-2021) s.57 proviso: *"no deduction shall be allowed from the dividend income, or
  income in respect of units of a Mutual Fund … other than deduction on account of interest expense, and in any previous year
  such deduction shall not exceed twenty per cent."*; 2025 Act s.93(2)(b) as enacted p.142 (same 20%); FA 2026 s.44(b), p.43,
  substitutes s.93(2): *"in respect of any dividend income or income from units of a Mutual Fund … no deduction shall be
  allowed."* (already in repo `2026-10-16-other-sources.md`).

Means for design: an IDCW reinvestment is two facts — income (other sources, dated record/payment date, amount) and a new lot
(units, NAV, allotment date, cost = reinvested amount). The year decides the tax: exempt before 1-4-2020, taxed after; that is
rule data keyed on the date received, not a flag on the lot.

Open points: TDS on unit income (1961 s.194K / 2025 Table) not researched; SID wording on reinvestment NAV not read.

---

## 2. Scheme merger / plan consolidation

**Q2a. Tax neutrality.** Finding (GAZETTE-equivalent, thc p.270 – 271):
- s.47(xviii): *"any transfer by a unit holder of a capital asset, being a unit or units, held by him in the consolidating scheme of a
  mutual fund, made in consideration of the allotment to him of a capital asset, being a unit or units, in the consolidated
  scheme of the mutual fund: Provided that the consolidation is of two or more schemes of equity oriented fund or of two or more
  schemes of a fund other than equity oriented fund."* Explanation (b): consolidating scheme merges *"under the process of
  consolidation of the schemes of mutual fund in accordance with the Securities and Exchange Board of India (Mutual Funds)
  Regulations, 1996"*; (c) "equity oriented fund" per *"clause (38) of section 10"*. Footnote: *"Ins. by Act 20 of 2015, s. 14
  (w.e.f. 1-4-2016)"*.
- s.47(xix): the same for *"the consolidating plan of a mutual fund scheme … in the consolidated plan of that scheme"*, no
  equity/non-equity proviso. Footnote: *"Ins. by Act 28 of 2016, s. 28 (w.e.f. 1-4-2017)"*.
- 2025 Act s.70(1)(zj), (zk), p.113: the same, *"subject to the condition that the consolidation is of two or more schemes–– (i)
  of an equity-oriented fund; or (ii) of a fund other than equity-oriented fund"*; definitions in the note to s.70, Sl.10–11,
  p.116, with its own "equity oriented fund" (*"more than 65% of the total proceeds"*) and the consolidation done *"as per the
  Securities and Exchange Board of India (Mutual Funds) Regulations, 1996"*.

**Q2b. Cost.** (The task's "s.49(2AE)" is the preference-share rule; plans are s.49(2AF).)
- s.49(2AD), thc p.274: units in a consolidated scheme — *"the cost of acquisition of the asset shall be deemed to be the cost of
  acquisition to him of the unit or units in the consolidating scheme"*; fn *"Ins. by Act 20 of 2015, s. 15 (w.e.f. 1-4-2015)"*.
- s.49(2AF), thc p.275: plans — same words for *"the consolidating plan of the scheme"*.
- s.49(2AE), thc p.275: equity shares from preference shares under s.47(xb) — not an MF rule.
- 2025 Act s.73(1) Table Sl.8 and Sl.10, p.120: the same two rules.

**Q2c. Holding period.**
- s.2(42A) Expl.1(i)(hd), thc p.51: *"there shall be included the period for which the unit or units in the consolidating scheme of
  the mutual fund were held by the assessee"* (fn *"Ins. by Act 20 of 2015, s. 3 (w.e.f. 1-4-2016)"*); (hg): the same for the
  consolidating plan (fn *"Ins. by s. 3, ibid. (w.e.f. 1-4-2017)"* — the ibid points at Act 7 of 2017).
- 2025 Act s.2(101), p.21, (VII) scheme and (IX) plan.

**Q2d. SEBI process.**
- Master Circular 2024 cl.2.2.1, p.37 (2026 cl.3.2.1, p.24, same words with "shall"): *"Any consolidation or merger of Mutual Fund
  schemes will be treated as a change in the fundamental attributes of the related schemes"*; cl.2.2.2.2(b): the letter to unit
  holders gives *"the option to exit at prevailing NAV without charging exit load"* and discloses *"4. Basis of allocation of new
  units by way of a numerical illustration"* and *"6. Tax impact of the consolidation on the unit holders"*; cl.2.2.2.5, p.39: not
  a fundamental-attribute change for the **surviving** scheme if its attributes do not change.
- MF Regulations 2026 (in force 1-4-2026, reg.1(2)), p.28, "Changes to scheme attribute": no change unless *"a. written
  communication … is sent to each unit holder; b. details … displayed on the website …; and c. unit holders are given an
  option to exit at the prevailing Net Asset Value without any exit load."* (Replaces 1996 reg.18(15A); the 1996 text itself was
  not read. Note: 2025 Act and 1961 Act definitions still name the **1996** Regulations — open point below.)
- Master Circular 2024 cl.17.8.1(III), p.422: on change in control resulting in consolidation, exit window *"not less than 30
  calendar days"*.

Means for design: a merger is a new event type (consolidating ISIN → consolidated ISIN, ratio from the AMC's allocation basis),
carrying the old lots' cost and dates forward — a fact; whether it is tax-neutral (same class only for schemes) is rule data per
year. The exit-option redemption is an ordinary sale.

Open points: (1) a merger of an equity-oriented scheme into a non-equity one fails the proviso — taxable transfer; the app needs
the class of both sides at the merger date. (2) Whether a consolidation done under the 2026 SEBI Regulations still meets
"in accordance with the … Regulations, 1996" in the tax definitions — not ruled; no amendment found in FA 2026 (searched only
s.93/s.70 areas). (3) Merger ratio comes from the AMC notice per merger, not a regulator dataset.

---

## 3. Segregated portfolio (side pocket)

Finding (REGULATOR-PRIMARY, SEBI circular 28-12-2018):
- B.1–3, p.1: *"'segregated portfolio' shall mean a portfolio, comprising of debt or money market instrument affected by a credit
  event, that has been segregated in a mutual fund scheme"*; *"'main portfolio' shall mean the scheme portfolio excluding the
  segregated portfolio"*; *"'total portfolio' shall mean the scheme portfolio including the securities affected by the credit
  event."*
- C.5(b), p.3: *"i. Segregated portfolio shall be effective from the day of credit event … iv. The NAV of both segregated and main
  portfolio shall be disclosed from the day of the credit event. v. All existing investors in the scheme as on the day of the
  credit event shall be allotted equal number of units in the segregated portfolio as held in the main portfolio. vi. No
  redemption and subscription shall be allowed in the segregated portfolio. However … AMC shall enable listing of units of
  segregated portfolio on the recognized stock exchange within 10 working days"*.
- C.6(b)(i), p.4: *"Investors redeeming their units will get redemption proceeds based on the NAV of main portfolio and will continue
  to hold the units of segregated portfolio."*
- C.7(a): holding statement with both NAVs *"as on the day of the credit event"* within 5 working days. C.9(a)(ii), p.6: recovery
  *"shall be immediately distributed to the investors in proportion to their holding in the segregated portfolio"*.
- Unchanged in substance in Master Circular 2026, p.75 (cl.(v) same words). 2024 cl.4.4.3.5 (substituted 01-11-2023) also
  allows segregation on actual default.

Tax (GAZETTE, FA 2020, in force 1-4-2020 by s.1(2)(a)):
- s.25, p.24, inserting s.49(2AG): *"The cost of acquisition of a unit or units in the segregated portfolio shall be the amount which
  bears, to the cost of acquisition of a unit or units held by the assessee in the total portfolio, the same proportion as the net
  asset value of the asset transferred to the segregated portfolio bears to the net asset value of the total portfolio immediately
  before the segregation of portfolios."* (2AH): *"The cost of the acquisition of the original units held by the unit holder in the
  main portfolio shall be deemed to have been reduced by the amount as so arrived at"*; Explanation: terms as in SEBI's
  28-12-2018 circular.
- s.3(iii), p.11, s.2(42A) Expl.1(i)(hh): *"there shall be included the period for which the original unit or units in the main
  portfolio were held by the assessee"*.
- 2025 Act s.73(1) Table Sl.11 (formula X = A × B / C) and Sl.12, p.120; note (b), p.122 (same SEBI circular); s.2(101)(X), p.21.

Means for design: an event "segregation" on a scheme ISIN with date, new segregated ISIN, and two published NAV figures (asset
transferred; total portfolio before) — facts; the split of cost (B/C) and carried holding period are rule data. Each original lot
splits into a main lot (cost × (1 − B/C)) and a segregated lot (cost × B/C), same acquisition date, same units. Recovery payouts
are a further event on the segregated lot.

Open points: the tax rule applies from 1-4-2020 (FA 2020); segregations between 28-12-2018 and 31-3-2020 have no deeming text
(NOT FOUND); recovery distributions' tax character not researched. B and C come from the AMC's press release, not a feed.

---

## 4. Switch between schemes; regular → direct plan

Finding:
- Master Circular 2024 cl.8.4.7.1 and 8.4.7.3, p.210: cut-off rules *"shall apply to 'switch in' transactions as if they were purchase
  transactions and to 'switch out' transactions as if they were repurchase transactions"*; *"In case of 'switch' transactions from one
  scheme to another, the allocation shall be in line with redemption payouts."* 2026 cl.9.4.1(e), (f), p.163: same in substance,
  *"the allocation amount for 'switch in' shall be equal to the redemption payouts from 'switch out' transaction."* (REGULATOR)
- Direct plan: SEBI CIR/IMD/DF/21/2012 D.1–2, p.3: *"Mutual funds/AMCs shall provide a separate plan for direct investments …
  The plan shall also have a separate NAV."* (REGULATOR-PRIMARY). C.1–3 of the same circular (single-plan structure; retail /
  institutional plans closed to new money) is the origin of the plan consolidations s.47(xix) covers.
- Tax: 1961 s.2(47)(i), thc p.53: *"'transfer', in relation to a capital asset, includes,— (i) the sale, exchange or relinquishment
  of the asset"*. s.47(xix) exempts only a consolidation of plans *"under the process of consolidation of the plans within a scheme
  … in accordance with"* SEBI's Regulations (AMC-driven). **Reading:** an investor's switch (scheme→scheme or regular→direct) is a
  redemption and a purchase, a transfer; no exemption found. Secondary (Value Research, labelled SECONDARY) says the same.
- Stamp duty is charged on switch-ins (HDFC addendum, §6).

Means for design: a switch is two linked trades (sell lot FIFO in source ISIN at its NAV; buy in target ISIN with amount =
redemption proceeds less stamp duty), sharing one reference; never a cost-carrying conversion. An AMC plan consolidation is a
different event (§2).

Open points: whether any CBDT circular treats regular→direct switches differently — NOT FOUND (not searched in CBDT).

---

## 5. Bonds: coupon, partial redemption, call; SGB premature redemption

**Repo already has:** holding period (12 months listed / zero coupon; else 24), s.50AA for MLDs and unlisted bonds/debentures
transferred from 23-7-2024 (B1–B4), zero coupon bond definition (B5–B7), 12.5% LTCG rate (B8); SGB redemption exemption 1961
s.47(viic) / 2025 s.70(1)(x) and its FA 2026 substitution (G1–G4), no indexation (G5–G6).

**Q5a. Coupon.** Taxed as "interest on securities" (1961 s.56(2)(id); 2025 s.92(2)(e)) — listed in repo U2/U4; the banker
commission deduction s.57(i)/s.93(1)(a) is in `OS-BANKER-COMMISSION.json`. No new research.

**Q5b. Partial redemption.**
- BSE notice 20261016-50, 16-10-2026 (EXCHANGE-PRIMARY): *"the following Companies have fixed Record Date for the purpose of Payment
  of Interest/ Part Redemption of Non-Convertible Debentures … Trading in the Debentures of the Companies will be with Reduced Face
  Value with effect from the below mentioned date"*; columns Record Date, Ex Date, *"Reduced Face Value Rs."* (e.g. INE443L07190,
  record/ex date 28/10/2026, *"Rs. 37500/- per debenture"*). Notice 20260916-11 the same form.
- Tax: **NOT FOUND** — no section apportions a bond's cost on a part repayment of principal. Reading: the repaid principal is a
  transfer (extinguishment of part of the right, s.2(47)(ii)) with cost apportioned pro rata to face value repaid; unconfirmed.

**Q5c. Call / put option.** NCS Regulations 2021 reg.15, Gazette p.8 (as made; later amendments not read; a secondary summary says
reg.15(6) notice was later amended): *"(1) … (a) have the right to recall such securities prior to the maturity date (call option);
or, (b) … right of redemption … (put option) … (3) The issuer or investor may exercise such right with respect to all … or …
a part … (4) In case of partial exercise … it shall be done on proportionate basis only. (5) No such right shall be exercisable
before the expiry of one year from the date of issue … (6) Issuer shall send notice … at least twenty-one days before … (9)(c)
inform the depositories for extinguishing the non-convertible securities that have been redeemed."*

**Q5d. SGB premature redemption.** RBI press release 2026-2027/1649, 04-12-2026 (prid=64127; read via WebFetch summary): tranche
SGB 2021-22 Series VIII, issued 07-12-2021, premature redemption due 07-12-2026; under GoI notification F. No. 4(5)-B(W&M)/2021 of
21-10-2021, *"premature redemption of Gold Bond may be permitted after fifth year from the date of issue"* on an interest date;
price = simple average of IBJA 999 closing price of the three business days before — *₹12,613 per unit* (2, 3, 4 Dec 2026). The
Scheme 2015 Gazette (G.S.R. 827(E)) itself still NOT READ (a search summary quotes its *"repayable on the expiration of eight
years"* and the fifth-year proviso — SECONDARY).
- **Design-relevant change (GAZETTE, repo G4):** FA 2026 s.43 substitutes 2025 s.70(1)(x): exempt only *"by way of redemption, of
  Sovereign Gold Bond … if held by an individual from the date of original issue till maturity"*. So from TY 2026-27 a
  **premature** redemption, or any redemption by a secondary-market buyer, is not within the exemption on this text; TY 2025-26
  (G1, "by way of redemption, by an assessee being an individual") draws no such line. This is a reading of the words; repo has
  not ruled it.

Means for design: bond events need record date, ex date, principal repaid per unit and the new face value (fact), plus call/put
redemptions (full or proportionate). SGB lots need issue date, whether bought at issue (original subscriber) and redemption kind
(maturity / premature) as facts, since the TY 2026-27 rule reads them.

Open points: partial-redemption cost split (no text); SGB Scheme notification text; RBI's per-tranche calendar is a data feed
(press releases per due date).

---

## 6. Stamp duty on mutual fund purchase

- Rate (GAZETTE, repo `2026-10-28-statutory-charge-rates.md` row 6): FA 2019 s.21(v), egazette 2019/198304 p.15, Article 56A(a)
  *"issue of security other than debenture; 0.005%"*; in force 1-7-2020 (S.O. 1226(E), 30-3-2020); unchanged through FA 2026.
- Mechanics (BROKER — HDFC MF addendum dated 30-06-2020): *"stamp duty will be levied on all applicable mutual fund transactions, such
  as purchase transactions (including switch-in transactions, triggers from existing registered Systematic Transactions viz. Systematic
  Investment Plans, Systematic Transfer Plans), Dividend re-investments, Dividend Transfer Plans, etc. wherein fresh units are
  allotted … Thus, the number of units allotted … would be reduced to the extent of levy of stamp duty. The stamp duty will be
  deducted from the net investment amount i.e. gross investment amount less any other deduction like transaction charge … computed at
  the rate of 0.005% on an inclusive method basis … ((Investment Amount – Transaction Charge) / 100.005*0.005) = ₹ 5. If the
  applicable Net Asset Value (NAV) is ₹ 10 per unit, then units allotted … = 9,999.50 units."* Applies from *"July 1, 2020"*.
- Master Circular 2026 p.631, p.641 (SID / KIM formats) require disclosure of *"Transaction charges and stamp duty"* only.

Means for design: for MF buys after 30-6-2020, units × NAV ≠ amount paid; record amount paid, stamp duty and units as facts; cost of
the lot = amount paid (duty included — reading of s.48 "cost of acquisition", not a cited clause). Before 1-7-2020 no duty. The
duty also applies to IDCW reinvestment and switch-ins, so §1 and §4 lots carry it.

Open points: the inclusive formula is an AMC/RTA practice (BROKER), not in the Stamp Act text read.

---

## Cross-cutting open points
1. Repo's `CorporateActionType` (`backend/src/main/java/com/thiru/wealthlens/corporate/dto/enums/CorporateActionType.java:6-14`) has
   no value for MF merger, plan consolidation, segregation, IDCW reinvestment, bond part-redemption or call; `AssetType` has
   MUTUAL_FUND, BOND, GOLD_BOND (`portfolio/dto/enums/AssetType.java:3-10`).
2. SEBI's 1996 MF Regulations are replaced by the 2026 Regulations from 1-4-2026; the tax Acts' definitions still cite 1996.
3. Facts the app cannot derive and must take from AMC/RBI/issuer notices: merger ratios, segregation NAVs (B, C), reinvestment NAV,
   reduced face values, SGB redemption prices.
