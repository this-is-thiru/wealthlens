# W-540 research 04 — holding movements that are not market trades (Indian demat accounts)

Researched 2026-12-11. Read-only on the repo. Copies and extracted text are under
`/private/tmp/claude-501/s/824743326166/scratchpad/w540-research/dl04/` (`web/` for the market documents).
Source classes: GAZETTE | REGULATOR-PRIMARY | EXCHANGE/DEPOSITORY-PRIMARY | BROKER | SECONDARY.

**Notes on the copies used**
- Income-tax Act, 2025: egazette `2025/265620.pdf`, sha256 `7acfb16fd7f3db8b…`. This is the same copy the repo uses (`sources/2026-10-27-capital-gains-computation.md`). **GAZETTE.**
- Income-tax Act, 1961: the thc.nic.in consolidation, sha256 `f008674f055d3002…`. This is the same copy the repo marks "READ (thc)". It is **not** a Gazette copy. Under the owner's strict rule (memory `strict-gazette-and-item-closeout`), the 1961 quotes below hold only as the repo already holds thc, until the amending Acts the footnotes name are read in the Gazette.
- Two SEBI circulars were read from copies hosted by third parties: aibi.org.in and adityabirlacapital.com. The text is SEBI's, including the circular numbers and signatures, but sebi.gov.in itself was not reached. The NSDL copies (nsdl.co.in) were not read: curl refused them because their TLS certificate has expired. I did not bypass that check, so NSDL circular texts come from copies hosted by DPs, and each is labelled.
- No SEBI document below was matched to its Gazette notification. SEBI circulars are not notified in the Gazette. The SEBI (Depositories and Participants) Regulations, 2018 are, but I did not read them.

---

## 1. IPO allotment — T+3 timeline; date of acquisition

**Question.** Under SEBI's 2023 T+3 regime, how do the dates of allotment, credit and listing relate? Which date is the date of acquisition for tax?

**Finding (quoted).**
- SEBI circular SEBI/HO/CFD/TPD1/CIR/P/2023/140, 9 Aug 2023, para 1: *"it has been decided to reduce the time taken for listing of specified securities after the closure of public issue to 3 working days (T+3 days) as against the present requirement of 6 working days (T+6 days); 'T' being issue closing date."*
- Para 9: *"On voluntary basis for public issues opening on or after September 1, 2023 and - Mandatory for public issues opening on or after December 1, 2023."*
- Annexure, timeline of activities:
  - *"Finalization of rejections and completion of basis — Before 6 pm on T+1 day"*
  - *"Approval of basis by Stock Exchange — Before 9 pm on T+1 day"*
  - *"Corporate action execution for credit of shares — Initiation before 2 pm on T+2 day / Completion before 6 pm on T+2 day"*
  - *"Filing of listing application … Before 7:30 pm on T+2 day"*
  - *"Publish allotment advertisement … before 9 pm on T+2 day"*
  - *"Trading starts — T+3 day"*
- Tax, 1961 s.2(42A) Explanation 1(i)(d) (repo `sources/2026-10-21-holding-period.md` row 4) and 2025 s.2(101)(c)(C)(II) (Gazette p.21). These cover a share *"subscribed to by the assessee on the basis of his right to subscribe"*, where the period runs *"from the date of allotment"*. That is a **rights** issue. Neither Act has a clause for shares bought in a fresh public issue (an IPO).

**Source.**
- SEBI circular 2023/140: REGULATOR-PRIMARY text, copy at http://aibi.org.in/Circulars/Reduction_of_timeline_for_listing_of_shares_in_Public_Issue_from_existing_T_6_days_to_T_3days.pdf, pp.1–4.
- 2025 Act: GAZETTE 2025/265620, p.21.
- 1961 Act: thc pp.49–50.

**For the design.**
- An IPO lot has three dates:
  - the basis or allotment step, about T+1;
  - the credit to the demat account by corporate action, T+2;
  - the first trading day, T+3.
- Before 1 Dec 2023 the gaps were longer: T+6 for issues opening before that date, unless an issue opted in from 1 Sep 2023. Store the **allotment date** as a fact, apart from the credit date, and never infer one from the other. History holds issues under both regimes.

**Open points.**
- No Gazette text fixes the date of acquisition for an IPO share. The rights clause is the nearest analogy, and the app should not treat it as the rule. NOT FOUND. Tried: s.2(42A) Expl. 1 and 2025 s.2(101)(c) read in full, and the repo greps (`allot`, `date of acquisition`). The owner should decide, or a CBDT instrument should be sourced.
- Where the allotment date itself sits (board or RTA resolution, T+1 or T+2) is not stated in the circular. The circular names only "basis" and "credit".
- I did not read how the credit shows in a depository statement (an IPO or corporate-action credit, not a trade).

---

## 2. Off-market transfers — reason codes; transfers between one's own accounts; gift

**Question.** Which reason codes do NSDL and CDSL use? What does a transfer between accounts with the same PAN look like? How is it taxed: no transfer, a gift under s.47(iii), cost under s.49(1), the holding period carried over?

**Finding (quoted) — the depositories.**
- CDSL Master Circular for DPs, CDSL/OPS/DP/POLCY/2026/257, 13 Apr 2026, para 4.4.4 (p.58 of the PDF): *"It has been decided to implement uniform / standardized reason codes for off-market transfers by both depositories, to provide an audit trail … reason code is mandatory in case of off market transactions (within CDSL or Inter Depository)"*.
- Same circular, 4.4.5: OTP is mandatory for every off-market transfer. 4.4.6: *"system level validation is being implemented by Depositories … to ensure that the off-market transfer is indeed for the purported reason"*.
- NSDL circular NSDL/POLICY/2019/0047, 31 Jul 2019. It refers to the standardised codes of NSDL/POLICY/2019/0041 (15 Jul 2019), *"effective from August 03, 2019 (phase 1) and from September 14, 2019 (phase 2)"*. It adds codes 14–19, including *"15 Transposition – Between joint account of same holders"* and *"16 Merger/ Demerger of corporate entity"*.
- The same 2019 circular, para 3: *"For transactions involving off-market transfers of securities between two entities including between family members / relatives, the reason code 'Gift', 'Donation' or 'for Off-Market Sale' may be used"*. Para 5: collateral to an NBFC or bank must use the *"pledge mechanism"*.
- NSDL "List A", w.e.f. 29 Jan 2021. Codes include:
  - *"1 Off-market Sale"*
  - *"3 Margin returned by stock broker/PCM"*
  - *"4 Transfer to Own account"*
  - *"12 Buy-back"*, *"13 Open offer for Acquisition"*
  - *"21 Transfer from Nominee/Surviving holder to beneficiary"*
  - *"27 Off-Market Swap"*, *"28 Delisting – Exit Offer"*
  - *"88 Transfer between Minor Account and Guardian Account"*, *"89 Transfer between specified family members"*
  - *"92 Gift"*, *"93 Donation"*, *"94 Refund of securities by IEPF Authority"*, *"95 ESOP/Transfer to employee"*
  - *"97 Erroneous Transfer pertaining to Client Securities"*
- The NSDL validation table, as reproduced by HDFC Bank as DP (dated Oct-2023). Code 4 is permitted *"provided PAN and pattern of holding i.e. account holders is same in source and target demat account"*. Where the target account is at CDSL, *"DP shall take Client Master List (CML) of target account for validation."*
- CDSL Master Circular 8.3.9: on closing an account, a target account that *"is not its own account i.e. not the same PAN both in source and target accounts"* needs an off-market instruction with OTP. 20.9.2 describes own-account transfers as ones *"where in there is no change in the Ownership"*.

**Finding (quoted) — tax.**
- 1961 s.47(iii), thc p.264. Nothing in s.45 applies to *"any transfer of a capital asset under a gift or will or an irrevocable trust"*, with this proviso: *"this clause shall not apply to transfer under a gift or an irrevocable trust of a capital asset being shares, debentures or warrants allotted by a company directly or indirectly to its employees under any Employees' Stock Option Plan or Scheme"*.
- 2025 s.70(1)(b), Gazette p.109. Section 67 does not apply to a transfer *"of a capital asset by an individual or a Hindu undivided family, under a will or a gift or an irrevocable trust"*. A search of s.70 (pp.109–114) for "stock option" found **no** ESOP proviso.
- 1961 s.49(1)(ii) (thc pp.273–274) and 2025 s.73(1) Table Sl. 1(a) (Gazette pp.118–119). An asset received *"under a gift or will"* is costed at *"the cost for which the previous owner of the property acquired it, as increased by the cost of any improvement"*. The repo already holds this (`sources/2026-11-01-land-sale-provisions.md` rows 26 and 28).
- The previous owner's holding period is included: 1961 s.2(42A) Expl. 1(i)(b); 2025 s.2(101)(c)(B)(I) (repo, row 29).
- 1961 s.45(2A) (thc pp.261–262) and 2025 s.67(7)(c) (Gazette p.105): for securities in a depository, *"the cost of acquisition and the period of holding of any securities shall be determined on the basis of the first-in-first-out method."*
- A transfer between one's own accounts: neither Act has a clause on it. Section 67 / s.45 charge a "transfer", and a move with no change in the beneficial owner is not given its own clause. NOT FOUND as a clause.

**Source.**
- CDSL Master Circular: EXCHANGE/DEPOSITORY-PRIMARY. CDSL's text in a copy hosted by avantis: https://avantiscdnprodstorage.blob.core.windows.net/legalupdatedocs/54751/CDSL-issued-the-Master-Circular-for-Depository-Participants-DPs-April142026.pdf.
- NSDL 2019/0047: DEPOSITORY-PRIMARY text, copy hosted by a DP: https://www.ilfsdp.com/finalnew/2019-0047-Policy-Change%20in%20Off-Market%20transfers%20reason%20codes.pdf.
- NSDL List A: copy hosted by a DP: https://www.ilfsdp.com/finalnew/Site/NSDL_OffMktReasonCode_Annexure_25062022.pdf.
- The code-4 validation: BROKER/DP reproduction: https://www.hdfc.bank.in/…/off-market-reason-code.pdf.
- Tax: 2025 Act GAZETTE; 1961 Act thc.

**For the design.**
- An off-market movement is an event with its own kind, carrying the reason code as published. It is never a BUY or SELL.
- Code 4 (same PAN, same holders) moves lots, and the original dates and costs move with them.
- Code 92/89 (a gift) creates a lot carrying the previous owner's cost and date, as facts.
- Codes 12, 13 and 28 (buyback, open offer, delisting) are tenders. They are disposals, and they are exactly the BAJAJ AUTO buyback rows.
- The ESOP-gift proviso exists only in the 1961 text. Whether a gift is "not a transfer" must therefore be versioned rule data, not code.

**Open points.**
- The code list changed on 3 Aug 2019, 14 Sep 2019 and 29 Jan 2021. Before 3 Aug 2019 the codes were different: CDSL discontinued code 3 (market sale) and code 7 (family transfers), per a search summary. That is SECONDARY and the CDSL 2019 communique was not read (its rathi.com copy returned 404).
- I did not read how an off-market debit or credit appears in a CAS or a DP transaction statement.
- NSDL/POLICY/2024/0090 and 2021/0122 were not read (expired NSDL certificate).

---

## 3. ESOP / RSU shares — cost and holding period

**Finding (quoted).**
- 1961 s.49(2AA), thc p.274: *"Where the capital gain arises from the transfer of specified security or sweat equity shares referred to in sub-clause (vi) of clause (2) of section 17, the cost of acquisition of such security or shares shall be the fair market value which has been taken into account for the purposes of the said sub-clause."* Footnote: substituted by Act 33 of 2009 s.23, w.e.f. 1-4-2010.
- 1961 s.49(2AB): the fringe-benefit-tax version, under s.115WC(1)(ba). Inserted by Act 22 of 2007 s.17, w.e.f. 1-4-2008.
- 2025 s.73(1) Table Sl. 4, Gazette p.119: *"Capital asset, being specified security or sweat equity shares, referred to in section 17(1)(d)"* → *"Fair market value taken into account for the purposes of the said clause."*
- Holding period, 1961 s.2(42A) Expl. 1(i)(hb), thc p.51: shares *"allotted or transferred, directly or indirectly, by the employer free of cost or at concessional rate to his employees (including former employee or employees), the period shall be reckoned from the date of allotment or transfer"*. Inserted by Act 22 of 2007 s.3, w.e.f. 1-4-2008.
- 2025 s.2(101)(c)(C)(V), Gazette p.21: the same words.
- The perquisite value is FMV on the exercise date. The repo has this as `PERQ-ESOP-001` / `PERQ-SPECIFIED-SECURITY` (`01-rulebook.md:769`, `:854`).
- Depository code *"95 ESOP/Transfer to employee"* applies only from a trust account of sub-type ESOP/ESPS (HDFC reproduction, item 8).

**Source.** GAZETTE 2025/265620 pp.21 and 119; thc pp.51 and 274; repo rulebook.

**For the design.**
- An ESOP or RSU lot's cost is the perquisite FMV, not the price paid. Its holding period starts on the allotment or transfer date.
- Both are facts to capture: the FMV taken into account, and the allotment date. A Gazette rule row should decide the cost, not the price on the credit.

**Open points.**
- RSUs of a foreign parent credited to a foreign broker are outside a demat account. Not researched.
- I did not read the Gazette copies of Act 33 of 2009 and Act 22 of 2007, so the 1961 boundaries rest on thc footnotes.

---

## 4. Short delivery and auction (NSE)

**Finding (quoted).** NSE Clearing, "NCL - FAQ SETTLEMENT" (nseclearing.in, file dated folder 2026-02):
- Q7: *"Failure of the seller to deliver securities and internal shortages submitted by the CM shall result in a buy-in auction. Auction shall be conducted on S day, 'S' being the Settlement Day … The settlement of the Auction Session shall happen on the subsequent day. There shall be no auction for securities belonging to trade for trade, block deal, securities under corporate action and for securities under T+0 settlement, shortages shall directly go for close-out."*
- Q8 (internal shortage): *"A facilitation fee of 1% of the value of securities … shall be levied."*
- Q9: *"The valuation price shall be 120% of settlement price … The settlement price shall be based on the last 30 minutes volume weighted average price across Exchanges."*
- Q10: *"In case the outstanding position has not been filled in or settled in the Auction Session, it shall be closed-out."*
- Q11: *"Close out shall be at the highest price prevailing across the Exchanges from the day of trading till the auction day or 20% above the settlement price on the auction day, whichever is higher."*

**Source.** EXCHANGE/DEPOSITORY-PRIMARY, https://www.nseclearing.in/sites/default/files/2026-02/NCL%20SETTLEMENT.pdf, pp.5–6.

**For the design.**
- A buyer who was short-delivered gets the shares one or more days late, from the auction. Or, when the auction fails, the buyer gets cash at the close-out price, and the buy never becomes a holding.
- An imported BUY may therefore have no matching credit. Its fact "closed out" is a distinct outcome, and it should not be modelled as a sale.
- The defaulting seller is debited at the auction or close-out price.

**Open points.**
- The auction's own price band, and the 5% markup for the corporate-action case, appear only in a search summary of NSE's "Shortages Handling" page. That page did not answer when fetched (timeout). SECONDARY, unverified.
- BSE / ICCL rules: NOT FOUND (not searched).
- How a tradebook or contract note shows an auction or close-out, and the tax character of close-out money: NOT FOUND.
- Earlier settlement cycles (T+2 before the move to T+1) change the dates. Not researched.

---

## 5. Trade cancellation or annulment by the exchange

**Finding (quoted).**
- SEBI Master Circular, Chapter 1 "Trading", §21.2, from Circular CIR/MRD/DP/15/2015 of 16 Jul 2015. Per 21.2.5, examination *"may be taken up either suo moto by stock exchange or upon receipt of request from a stock broker"*.
- 21.2.5.4: requests come *"within 30 minutes from execution of trade(s)"*, or exceptionally *"no longer than 60 minutes"*.
- 21.2.5.7: there is an alternative of *"resetting the price of trade(s)"*.
- 21.2.5.8: *"only in exceptional cases, after recording reasons in writing"*.
- 21.2.5.10: *"Stock exchange shall convey its reasoned decision on annulment of trade(s) or price reset to all counterparties … shall also publish details of such decision on its website."*
- 21.2.8: annulment for *"wilful misrepresentation or manipulation or fraud"* follows the exchange byelaws.
- NSE circular NSE/SURV/62493, 18 Jun 2024 (Reversal Trade Cancellation Mechanism, cash market). *"the Exchange shall automatically cancel the trade on an intra-day basis. Upon such trade cancellations, trading member shall get below message … Trade CXL: <Trade details> Trade Cancelled by Exchange"*. It applies to illiquid scrips listed monthly, between 10:30 a.m. and 3:00 p.m., and was *"made live from July 07, 2024"*.
- NSE/SURV/65645, 17 Dec 2024, extends RTCM to equity derivatives.

**Source.**
- REGULATOR-PRIMARY: https://www.sebi.gov.in/sebi_data/commondocs/dec-2024/RE_Chapter%201%20-%20Trading%20-%20NEW_p.pdf, pp.71–73.
- EXCHANGE-PRIMARY: https://nsearchives.nseindia.com/content/circulars/SURV62493.pdf and https://nsearchives.nseindia.com/content/circulars/SURV65645.pdf.

**For the design.**
- Cancellation exists. It happens intraday, or at the latest before the next trading day, so a broker file made after the day should not contain a cancelled trade.
- A **price reset** is the case that changes a recorded trade's price. The app needs an "amend or void a recorded trade" path, with the reason kept.

**Open points.**
- Whether broker tradebooks drop a cancelled trade, or show it with a mark: NOT FOUND (broker files not researched).
- BSE's annulment page: not read.

---

## 6. Margin pledge / re-pledge — ownership and statements

**Finding (quoted).** SEBI circular SEBI/HO/MIRSD/DOP/CIR/P/2020/28, 25 Feb 2020:
- Para 2: *"With effect from June 01, 2020, TM / CM shall, inter alia, accept collateral from clients in the form of securities, only by way of 'margin pledge', created in the Depository system in accordance with Section 12 of the Depositories Act, 1996 read with Regulation 79 of the SEBI (Depositories and Participants) Regulations, 2018"*.
- Para 3: *"It is clarified that an off-market transfer of securities leads to change in ownership and shall not be treated as pledge."*
- Para 4: *"Transfer of securities to the demat account of the TM / CM for margin purposes (i.e. title transfer collateral arrangements) shall be prohibited."*
- Para 6: *"a client shall pledge securities with TM, and TM shall re-pledge the same with CM, and CM in turn shall re-pledge the same to Clearing Corporation (CC). The complete trail of such re-pledge shall be reflected in the de-mat account of the pledgor."*
- Para 11: funded stocks under the margin trading facility are held *"only by way of pledge"* in a *"Client Securities under Margin Funding Account"*.
- Para 12: existing *"Client Margin/ Collateral"* accounts must close *"by June 30, 2020"*, with the securities transferred back to the clients.
- Annexure A para 5: *"In client account, margin pledge or re-pledge shall be reflected against each security, if it is pledged / re-pledged and in whose favour i.e. TM / CM / CC."*
- Annexure A paras 9–15: on default, the TM/CM/CC *"invoke"* the pledge.

CDSL Master Circular 2026, 4.10 (pp.64–65), on securities a client has bought but not paid for:
- They are credited to the client, and *"simultaneously an auto pledge instruction will be set up … in favor of the corresponding CUSPA of a TM/CM. Hence such unpaid securities will be reflected under 'Pledge' balance in the demat account of unpaid client"*.
- If unpaid, the TM *"can dispose off such unpaid securities in the market within five trading days after the pay-out"*.
- If no action is taken within seven trading days, *"the pledge on securities shall be auto released"*.

**Source.**
- REGULATOR-PRIMARY text, copy hosted by a broker: https://stocksandsecurities.adityabirlacapital.com/SEBI_Circular_19112020_25022020.pdf, PDF pp.4–11.
- DEPOSITORY-PRIMARY: the CDSL Master Circular, as in §2.
- The implementation date was moved to 1 Aug 2020 by SEBI/HO/MIRSD/DOP/CIR/P/2020/88. That comes from search summaries only (SECONDARY) and was not read.

**For the design.**
- A pledge, re-pledge, release or CUSPA pledge does not change ownership. These are balance-status facts (free vs pledged), never lots in or out.
- Only an **invocation** disposes of shares. It is a sale or transfer by the pledgee, and it needs its own event with the date and price.
- Statements before mid-2020 may show real off-market moves to a broker's "Client Margin/Collateral" account and back (NSDL code 3, "Margin returned by stock broker"). Those must be read as transfers between the user and the broker. They are not sales.

**Open points.**
- The tax character of a pledge invocation (a transfer by the depository on the beneficial owner's behalf, 1961 s.45(2A) / 2025 s.67(7)): not researched.
- The Gazette copy of the DP Regulations 2018, Reg. 79: not read.
- The extension circular 2020/88 and the CDSL margin-pledge communiques: not read.

---

## Copies (sha256, first 16 hex characters)
- ita2025 `7acfb16fd7f3db8b`, thc1961 `f008674f055d3002`
- t3aibi `4870cdf81ea97d8a`, pledgeABC `82b0fa486e68d30b`, sebich1 `eae85fd548baa565`
- cdslmc `75332568477a777f`, rc2019ilfs `4c2da8c943f92098`, rcListA `6544d3a8fcefd059`, hdfcrc `f1320e60b3abcc79`
- ncl `1e8c83b0a47d1538`, surv1 `1d9931644f78c484`, surv2 `065e0117043f4500`
