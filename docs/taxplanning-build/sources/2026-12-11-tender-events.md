# W-540 research 02 — Tender-type corporate events in India and how they settle

Researched 2026-12-11 for the W-540 design plan (\`docs/taxplanning-build/plans/W-540.md (tag docs-history-m6)\`). Read-only on the repo.
Every quote below was read in this session from the file named, downloaded to the scratchpad
(\`/private/tmp/claude-501/s/824743326166/scratchpad/w540-research/dl02\`, \`dl02s\`, \`eg02\`; \`dl/256436.pdf\`).
Text was extracted with pypdf; spacing glitches from extraction ("buy -back", "sh are") are fixed only where
they split a word, nothing else is changed.

Source classes: GAZETTE | REGULATOR-PRIMARY | EXCHANGE/DEPOSITORY-PRIMARY | ISSUER-PRIMARY (the company's own
offer document filed with SEBI — primary for the facts of that offer, not for law) | BROKER | SECONDARY.

## Documents read

| Id | Document | URL | Bytes / sha256 (first 16) | Class |
|---|---|---|---|---|
| G1 | SEBI (Buy-Back of Securities) Regulations, 2018, No. SEBI/LAD-NRO/GN/2018/32, Gazette of India Extraordinary Part III—Sec. 4, No. 344, Tuesday 11 Sep 2018 (regulations at pp.26–44 of a 44-page issue) | https://egazette.gov.in/WriteReadData/2018/189793.pdf | 2,107,989 / \`1e9a3259d3389ea8\` | GAZETTE |
| G2 | Finance (No. 2) Act, 2019 (No. 23 of 2019, 1 Aug 2019) | https://egazette.gov.in/WriteReadData/2019/209695.pdf | 1,450,193 / \`90a4a84c17a74cc7\` | GAZETTE |
| G3 | Taxation Laws (Amendment) Act, 2019 (No. 46 of 2019, 11 Dec 2019) | https://egazette.gov.in/WriteReadData/2019/214648.pdf | 727,523 / \`1305fd21041b7cfd\` | GAZETTE |
| G4 | Finance Act, 2016 | https://egazette.gov.in/WriteReadData/2016/169739.pdf | 784,345 / \`d204237dc5cb6657\` | GAZETTE |
| G5 | Finance (No. 2) Act, 2024 (No. 15 of 2024, 16 Aug 2024), CG-DL-E-16082024-256436 | https://egazette.gov.in/WriteReadData/2024/256436.pdf | 2,477,172 / \`16bf85c2bd66af15\` (equal to the repo's record in \`sources/2026-10-31-land-building-cap.md\`) | GAZETTE |
| G6 | Income-tax Act, 2025 (30 of 2025), CG-DL-E-22082025-265620 | https://egazette.gov.in/WriteReadData/2025/265620.pdf | 6,428,678 / \`7acfb16fd7f3db8b\` (equal to the repo's record) | GAZETTE |
| G7 | Finance Act, 2026 (No. 4 of 2026, 30 Mar 2026), CG-DL-E-31032026-271439 | https://egazette.gov.in/WriteReadData/2026/271439.pdf | 1,600,615 / \`f01136356e61b253\` | GAZETTE |
| R1 | SEBI Buy-back Regulations 2018, consolidated "[Amended upto July 06, 2026]" | https://www.sebi.gov.in/sebi_data/attachdocs/jul-2026/1784895062551.pdf | — | REGULATOR-PRIMARY |
| R2 | SEBI circular CIR/CFD/POLICYCELL/1/2015, 13 Apr 2015 | https://www.sebi.gov.in/sebi_data/attachdocs/1428927142167.pdf | — | REGULATOR-PRIMARY |
| R3 | SEBI circular CFD/DCR2/CIR/P/2016/131, 9 Dec 2016 | http://aibi.org.in/Circulars/SEBI%20Circular%20-%20tender%20offers%202016%20-%20December%2009,%202016.pdf (copy hosted by the merchant bankers' association; sebi.gov.in copy not located) | — | REGULATOR-PRIMARY text, SECONDARY host |
| R4 | SEBI circular SEBI/HO/CFD/DCR-III/CIR/P/2021/615, 13 Aug 2021 | https://www.sebi.gov.in/sebi_data/attachdocs/aug-2021/1628873182457.pdf | — | REGULATOR-PRIMARY |
| R5 | SEBI SAST Regulations 2011, consolidated "[Amended upto December 5, 2025]" | https://www.sebi.gov.in/sebi_data/attachdocs/aug-2026/1785911192198.pdf | — | REGULATOR-PRIMARY |
| R6 | SEBI Delisting Regulations 2021, consolidated "[Amended upto September 3, 2025]" | https://www.sebi.gov.in/sebi_data/attachdocs/aug-2026/1786948319926.pdf | — | REGULATOR-PRIMARY |
| R7 | SEBI circular SEBI/HO/MRD/MRD-PoD-3/P/CIR/2023/10, 10 Jan 2023 (OFS framework) | https://www.sebi.gov.in/sebi_data/attachdocs/jan-2023/1673349770173.pdf | — | REGULATOR-PRIMARY |
| I1 | Bajaj Auto Ltd, Letter of Offer dated 2 Mar 2024 (65 pp.) | https://www.sebi.gov.in/sebi_data/commondocs/mar-2024/Bajaj_Auto_Limited_LOO_p.pdf | 2,114,586 | ISSUER-PRIMARY |
| I2 | Bajaj Auto Ltd, Post Buyback Public Announcement dated 21 Mar 2024 (1 p., image) | https://www.sebi.gov.in/sebi_data/commondocs/mar-2024/Bajaj_Auto_Limited_PBPA_p.pdf | 2,434,814 | ISSUER-PRIMARY |

Repo first (as the owner's rule requires): \`rg\` over \`docs/taxplanning-build/sources/\`, \`docs/taxplanning-design/\` and
\`backend/src/main/resources/rulepacks/\` found the s.57 second proviso (F(No.2)A 2024 s.24(c), G5 p.24) quoted in
\`rulepacks/timeline/law/rules/OS-DIVIDEND-INTEREST.json\` and \`OS-OTHER-EXPENDITURE.json\`, the ITR cell
\`forms/itr-cells/OS_DIVIDEND_2_22_F.json\`, and \`coverage.json:646\` (s.46A \`DEFERRED\`) and \`:854\` (s.115QA
\`DEFERRED\`). No repo source quotes s.2(22)(f), s.46A, s.10(34A) or s.115QA themselves; those were read fresh from G2–G7.

---

## Q1. SEBI (Buy-back of Securities) Regulations, 2018 — the tender-offer route

### Finding

**Gazette text as notified (G1, 11 Sep 2018):**

- Reg. 2(i)(n), G1 p.27: *"'small shareholder' means a shareholder of a company, who holds shares or other specified
  securities whose market value, on the basis of closing price of shares or other specified securities, on the
  recognised stock exchange in which highest trading volume in respect of such securities, as on record date is not
  more than two lakh rupee"*.
- Reg. 6, G1 p.31: *"A company may buy-back its shares or other specified securities from its existing securities
  holders on a proportionate basis in accordance with the provisions of this Chapter: Provided that fifteen per cent of
  the number of securities which the company proposes to buy-back or number of securities entitled as per their
  shareholding, whichever is higher, shall be reserved for small shareholders."*
- Reg. 9, G1 p.32: *"(v) The date of the opening of the offer shall be not later than five working days from the date
  of dispatch of the letter of offer. (vi) The offer for buy-back shall remain open for a period of ten working days.
  (vii) The company shall facilitate tendering of shares by the shareholders and settlement of the same, through the
  stock exchange mechanism in the manner as provided by the Board. (viii) The company shall accept shares or other
  specified securities from the securities holders on the basis of their entitlement as on record date. (ix) The shares
  proposed to be bought back shall be divided into two categories; (a) reserved category for small shareholders and
  (b) the general category for other shareholders, and the entitlement of a shareholder in each category shall be
  calculated accordingly."* Explanation: *"Holdings of multiple demat accounts would be clubbed together for
  identification of small shareholder if sequence of Permanent Account Number for all holders is matching."*
  *"(x) After accepting the shares or other specified securities tendered on the basis of entitlement, shares or other
  specified securities left to be bought back, if any in one category shall first be accepted, in proportion to the
  shares or other specified securities tendered over and above their entitlement in the offer by securities holders in
  that category and thereafter from securities holders who have tendered over and above their entitlement in other
  category."*
- Reg. 10(ii), G1 p.33: *"The company shall complete the verification of offers received and make payment of
  consideration to those holders of securities whose offer has been accepted and return the remaining shares or other
  specified securities to the securities holders within seven working days of the closure of the offer."*

**Changes since (R1, consolidated to 6 Jul 2026; amendment footnotes quoted):**

- Reg. 9(v) now *"not later than four working days from the record date"* — fn.43: *"Substituted by the … (Amendment)
  Regulations, 2023 w.e.f. 09.03.2023 for the words 'five working days from the date of dispatch of the letter of
  offer'"*.
- Reg. 9(vi) now *"five working days"* — fn.44: *"… 2023 w.e.f. 09.03.2023 for the words 'ten'"*.
- Reg. 10(ii) now *"within five working days of the closure of the offer"* — fn.74: *"… 2023 w.e.f. 09.03.2023 for
  the words 'seven'"*.
- Reg. 6 proviso, reg. 2(i)(n), reg. 9(viii)–(x): unchanged in R1.
- R1's closing note lists the amending notifications: 29 Jul 2019, 19 Sep 2019, 3 Aug 2021, 7 Feb 2023
  (GN/2023/120), 17 May 2024 (GN/2024/180), 20 Nov 2024 (GN/2024/210), 6 Jul 2026 (GN/2026/306).
- Open-market buy-back through the exchange (a different event — the company buys in the ordinary market): reg. 4
  proviso in R1: *"buy-back from the open market through the stock exchange shall not be allowed with effect from April
  1, 2025 [till July 31, 2026]"*, and *"[with effect from August 1, 2026 …]"* (2026 amendment, w.e.f. 01.08.2026).

**Who sets the procedure:** reg. 9(vii) leaves "the manner" to SEBI circulars — Q2.

### Source
GAZETTE: G1, pp.27, 31, 32, 33 (Part III—Sec. 4, No. 344, 11 Sep 2018). REGULATOR-PRIMARY: R1, fns 43, 44, 74, note p.57.
The 2023 amending notification's own Gazette copy (7 Feb 2023) was **not located**; the 2023 changes rest on R1's
footnotes.

### What it means for the app's design
- A tender buyback is a **two-quantity** fact per holder: shares *tendered* and shares *accepted*; acceptance is
  proportional and two-tiered (entitlement, then the excess pool), so the app cannot compute it — it must be **entered
  or read from a statement**.
- The timeline constants (5 vs 10 working days; 5 vs 7 for payment/return) changed on 9-3-2023: store the offer's own
  dates (record date, open, close, settlement), never derive them.

### Open points
- Gazette copy of the 2023 amendment (GN/2023/120) not read.
- The regulations say "return the remaining shares"; they do not say how the return appears in a broker's tradebook.

---

## Q2. SEBI circulars on the stock-exchange mechanism for tender offers

### Finding

**Before 1 Jul 2015:** no exchange mechanism; R2 ¶3(c), (d) refer to *"the existing 'tender offer method'"* (off-market,
through the registrar). Not further researched.

**R2, 13 Apr 2015** (applies *"to all the offers for which Public Announcement is made on or after July 01, 2015"*,
¶3(a); covers buy-back, takeover and delisting, ¶1): Annexure 1 —
(h) *"Such shares would be transferred to a special account of the clearing corporation specifically created for this
purpose prior to placing the bid."*
(l) *"Once the basis of acceptance is finalised, the clearing corporation would facilitate execution and settlement of
trades by transferring the required number of shares from the special account to the escrow account of the acquirer/
company."* (m) *"The trades shall be carried out in the manner similar to settlement of trades in the secondary market
process …"* (n) *"Excess shares, if any, would be returned to the seller brokers by Clearing Corporation."*
(o) *"The seller broker would then issue contract note for the shares accepted and also return the balance to their
respective clients."*

**R3, 9 Dec 2016** (applies *"to all the offers for which Public Announcement is made on or after January 02, 2017"*,
¶6): ¶3 *"transfer of shares of shareholders under the tender offers would be made directly to the account maintained
by the clearing corporation … consideration for the accepted shares in the tender offer and shares tendered but not
accepted under such offer would be credited directly to shareholders' bank and demat accounts respectively."*
Annexure: new (l) *"Once the basis of acceptance is finalised, CC would transfer unaccepted shares directly to the
shareholders account."*; (o) substituted: *"The seller broker would then issue contract note for the shares accepted in
the offer."*

**R4, 13 Aug 2021** (applies *"to all the tender offers for which Public Announcement is made on or after October 15,
2021"*, ¶5; open offers, buy-backs and delisting offers): ¶2 *"Under the existing mechanism, the shares tendered by the
shareholders are required to be directly transferred to the account maintained by the Clearing Corporation …"*;
¶3 *"a lien shall be marked against the shares of the shareholders participating in the tender offers. Upon
finalization of the entitlement, only accepted quantity of shares shall be debited from the demat account of the
shareholders. The lien marked against unaccepted shares shall be released. … All other procedures shall remain
unchanged."* Annexure (a)(iv) *"CC will cancel excess blocked securities and securities shall become free balance in
shareholder's account."* (a)(v) *"On settlement date, all blocked shares mentioned in accepted bid shall be transferred
to CCs."*

**Answer to the question asked:**
- Current mechanism (PA on or after 15-10-2021): **yes** — tendered shares are blocked by a lien in the holder's own
  demat account; only the accepted quantity is debited on the settlement date; unaccepted shares are released from the
  block back to free balance (never left the account). The 2016 clause (o), *"contract note for the shares accepted"*,
  stands ("All other procedures shall remain unchanged").
- 2-1-2017 to 14-10-2021: **yes** — all tendered shares were transferred out to the clearing corporation; unaccepted
  shares were transferred back directly to the demat account.
- 1-7-2015 to 1-1-2017: all tendered shares went to the clearing corporation's special account; unaccepted shares came
  back to the seller broker, who returned them to the client.
- The trigger date in each circular is the **public announcement date** of the offer, not the tender date.

**"2023 change moving to T+1":** **NOT FOUND.** No SEBI circular was found that moves tender-offer settlement to T+1
or that introduced the lien in 2023; the lien is 2021 (R4). The 2023 changes found are the Buy-back Regulation timeline
cuts of 9-3-2023 (Q1) and circular SEBI/HO/CFD/PoD-2/P/CIR/2023/35 of 8-3-2023, which Bajaj's post-offer announcement
(I2 ¶1.2) lists among the circulars it followed. Searched: sebi.gov.in circular listings via web search, "T+1 tender
offer settlement" queries; the 2023/35 circular's own text was **not reached** (secondary summaries say it concerns
open-market buy-backs — unverified).

### Source
REGULATOR-PRIMARY: R2 pp.1, 4–5 (13 Apr 2015); R3 pp.1–4 (9 Dec 2016; text from the aibi.org.in copy); R4 pp.1–4
(13 Aug 2021). Gazette: circulars are not Gazette-notified (they are issued under s.11(1) SEBI Act read with reg. 9(vii)
of the Buy-back Regulations, R4 ¶7).

### What it means for the app's design
- For an offer announced on or after 15-10-2021, the **unaccepted shares are not a trade and not a re-acquisition** —
  no debit ever happened. A broker row showing them as a BUY is bookkeeping. Only the accepted quantity is a disposal
  (with a contract note).
- For older offers (2015 – 2021) the shares did physically leave and come back, but it is the same holding returning;
  the app still records only the accepted quantity as disposed. The mechanism era is a fact of the event (its PA date),
  usable as display context, not as a rule.

### Open points
- Whether the return of unaccepted shares in the 2015–2021 mechanism is a "transfer" for capital-gains purposes is a
  tax question; **no Gazette text was read on it**. Do not let the app assume either way without a source.
- The clearing corporations' (NSE Clearing / ICCL) settlement-number circulars for a given offer were not read.

---

## Q3. Bajaj Auto buyback 2024

### Finding

From I1 (Letter of Offer dated 2 Mar 2024), cover and §1 "Schedule of Activities" (p.3):
- Price and route (cover): *"… ON A PROPORTIONATE BASIS BY WAY OF THE 'TENDER OFFER' ROUTE AS PRESCRIBED UNDER THE
  BUYBACK REGULATIONS, THROUGH STOCK EXCHANGE MECHANISM AT A PRICE OF ₹ 10,000/- (RUPEES TEN THOUSAND ONLY) PER EQUITY
  SHARE PAYABLE IN CASH FOR AN AGGREGATE CONSIDERATION NOT EXCEEDING ₹ 4,000 CRORE"*; size 40,00,000 shares.
- Schedule (p.3): Board meeting *"January 08, 2024"*; postal-ballot result *"February 15, 2024"*; Public Announcement
  *"February 16, 2024"* (published *"February 19, 2024"*); **Record Date *"February 29, 2024 Thursday"***; LoO dispatch by
  *"March 4, 2024"*; **opening *"March 6, 2024"*, closing *"March 13, 2024"***; registrar verification by *"March 18,
  2024"*; **"Last date of providing Acceptance/Non-acceptance of tendered Equity Shares to the Stock Exchange by the
  Registrar March 19, 2024 Tuesday"**; **"Last date of settlement of bids on the Stock Exchange March 20, 2024
  Wednesday"**; **"Last date of dispatch of share certificate(s) by the Registrar/return of unaccepted demat Equity
  Shares by Stock Exchange to Seller Member/Eligible Shareholders March 20, 2024"**; extinguishment by *"March 26,
  2024"*. Note: *"Wherever last dates are mentioned … such activities may happen on or before the respective last
  dates."*
- Entitlement (cover): *"Reserved Category for Small Shareholders 7 Equity Shares for every 27 Equity Shares held on the
  Record Date"*; *"General Category for all other Eligible Shareholders 1 Equity Share for every 82 Equity Shares held
  on the Record Date"*. Small Shareholder (p.6): market value *"not more than ₹2,00,000 … as on the Record Date i.e.,
  Thursday, February 29, 2024"*. Reservation (p.8, board resolution): *"15% of the total number of Equity Shares which
  the Company proposes to Buyback or such number of Equity Shares entitled as per the shareholding of small
  shareholders, as on the Record Date, whichever is higher, shall be reserved for the small shareholders"*.
- Mechanism (¶20.22.4, p.52): *"The lien shall be marked by the Seller Member in the demat account of the Shareholders
  for the shares tendered in tender offer."* ¶20.26.6 (p.55): *"Clearing Corporations will cancel the excess or
  unaccepted blocked shares in the demat account of the shareholder. On settlement date, all blocked shares mentioned in
  the accepted bid will be transferred to the Clearing Corporations."* ¶20.26.2: *"the Clearing Corporation will make
  direct funds pay-out to the respective Eligible Shareholders' bank account linked to its demat account."*
- STT (¶21.5, p.58): *"Since the Buyback of shares shall take place through the settlement mechanism of the Stock
  Exchange, Securities Transaction Tax at 0.1% of the value of the transaction will be applicable."* (issuer's
  statement, not law).

From I2 (Post Buyback Public Announcement dated 21 Mar 2024; read as an image):
- ¶1.3 *"The Tendering Period for the Buyback opened on Wednesday, March 6, 2024, and closed on Wednesday, March 13,
  2024 (both days inclusive)."*
- ¶2.3 table: Reserved Category for Small Shareholders — reserved **6,00,000**, valid applications **4,86,890**, validly
  tendered **11,43,140**, **190.52 %** response; General — 34,00,000 reserved, 10,598 applications, 2,64,35,255
  tendered, 777.51 %; total 2,75,78,395 tendered against 40,00,000, *"approximately 6.89 times"*.
- ¶2.4 *"The communication of acceptance/rejection has been sent electronically by the Registrar to the eligible
  Eligible Shareholders on Wednesday, March 20, 2024."*
- ¶2.5 *"The settlement of all valid bids … was completed by the Indian Clearing Corporation Limited and the National
  Securities Clearing Corporation Limited … on Wednesday, March 20, 2024."*
- ¶2.7 *"Equity Shares held in dematerialized form accepted under the Buyback were transferred to the Company's Demat
  Account on Wednesday, March 20, 2024. The unaccepted Equity Shares in dematerialized form have been returned to the
  respective Eligible Shareholders/lien removed by the Clearing Corporations on Wednesday, March 20, 2024."*
- ¶2.8 extinguishment *"currently under process and shall be completed on or before Tuesday, March 26, 2024."*
- **Final acceptance ratio for the reserved category: not published** in I2 as a ratio. From the table only:
  6,00,000 ÷ 11,43,140 = 52.49 % of shares validly tendered in that category were bought (by hand; this is
  arithmetic on the issuer's figures, not a published ratio, and an individual's acceptance depends on their
  entitlement and excess tender).

### Source
ISSUER-PRIMARY: I1 pp. cover, 3, 6, 52–55, 58; I2 ¶¶1.3, 2.3–2.8 (both filed on SEBI's site; filing page
https://www.sebi.gov.in/filings/buybacks/feb-2024/bajaj-auto-limited_81566.html).

### What it means for the app's design
- The W-540 draft's secondary facts are now confirmed from the primary offer documents: ₹10,000, record date
  29 Feb 2024, tendering 6–13 Mar 2024, acceptance communicated 19–20 Mar, settlement 20 Mar 2024, reserved ratio
  7 per 27. The draft's "about 26 %" is the entitlement ratio (7/27 = 25.9 %), **not** an acceptance ratio — correct
  that line in A2.
- Reading of the observed Fyers rows (SELL 1 @ 10,000 dated 19 Mar, BUY 1 @ 10,000 dated 19 Mar, non-exchange ids):
  under this offer's lien mechanism an unaccepted share is never debited, so a BUY row can only be the broker's
  representation of the lien release — consistent with the share **not** being accepted. For 1 share held, the
  entitlement is 7/27 × 1 = 0 whole shares, so any acceptance came only from the excess pool. **Inference, not
  confirmed:** the user's bank ledger (a ₹10,000 pay-out on 20 Mar 2024, ¶2.6) or the holdings after 20 Mar settles it.

### Open points
- The settlement-number circulars of NSE Clearing / ICCL for this offer were not read.
- Fyers' file format for tender rows is BROKER-class knowledge not researched here (no Fyers help page read).

---

## Q4. Open offers (SAST 2011) and delisting (Delisting 2021): same exchange window?

### Finding
- **Open offers.** R5 reg. 18(6A): *"The acquirer shall facilitate tendering of shares by the shareholders and
  settlement of the same, through the stock exchange mechanism as specified by the Board."* — fn.88: *"Inserted by the
  SEBI (Substantial Acquisition of Shares and Takeovers) (Amendment) Regulations, 2015, w.e.f. 24-03-2015."* Reg. 18(8):
  tendering period *"shall remain open for ten working days"*; 18(9): *"Shareholders who have tendered shares in
  acceptance of the open offer shall not be entitled to withdraw such acceptance during the tendering period."*
  Reg. 21(2): payment *"within ten working days of the expiry of the tendering period"*.
- **Delisting.** R6 reg. 17(1): the bidding/tendering period *"shall begin within seven working days from the date of
  the detailed public announcement and shall remain open for five working days"*; 17(2): *"The acquirer shall
  facilitate the tendering of shares by the shareholders and settlement of the same, through the stock exchange
  mechanism as specified by the Board."*; reg. 18: *"The equity shares shall be tendered/offered by the public
  shareholders, including by way of marking a lien through the stock exchange mechanism, in the manner specified by the
  Board."* On failure, reg. 23(2)(a): the shares tendered or offered *"shall be released- (i) on the date of disclosure of the
  outcome …"*; reg. 14(9) releases the last 1 % of escrow *"post return of the shares to the public shareholders or
  confirmation of revocation of lien marked on their shares"*.
- **Same mechanism:** R2 (2015), R3 (2016) and R4 (2021) each cover takeovers/open offers, buy-backs and delisting
  together (R4 subject: *"Tendering of shares in open offers, buy-back offers and delisting offers by marking lien in
  the demat account of the shareholders"*; issued under SAST reg. 18(6A), Buy-back "regulation 9(iii)" and Delisting regs. 17(2), 18, R4 ¶7 — the
  stock-exchange clause in the Gazette text G1 is reg. 9(vii); 9(iii) is the clause on shareholders who did not receive
  the offer form). So **yes**: since 15-10-2021 all three settle through the
  exchange's acquisition window with lien-marking and debit of the accepted quantity only.
- Differences that matter: an open offer has **no record-date entitlement** (acceptance is the merchant banker's basis
  of acceptance, R2 Annexure (j)); a delisting either succeeds (all tendered shares bought at the discovered or offered
  price) or **fails** (all tendered shares released, none bought); a successful delisting also leaves a residual exit
  window for non-tenderers (R6 reg. 26 — not read in full here).

### Source
REGULATOR-PRIMARY: R5 regs. 18(6A), 18(8)–(10), 21(2) (pp.54–59); R6 regs. 14(8)–(9), 17, 18, 23(2) (pp.13–20); R4 ¶7.
Gazette copies of the SAST 2015 amendment and the Delisting 2021 regulations were **not** looked for.

### What it means for the app's design
- One "tender event" shape fits all three: event type (BUYBACK_TENDER / OPEN_OFFER / DELISTING carried as itself),
  offer price, tendering window, settlement date, per-holder tendered and accepted quantities. Delisting adds an
  outcome (succeeded / failed) and, for a reverse book-building, a discovered price that is known only afterwards.
- A failed delisting or an unaccepted tender produces **no** disposal; the app must not need a "return" row to undo one.

### Open points
- Tax treatment of open-offer and delisting proceeds was **not** researched (they are transfers in the ordinary course,
  not s.68 buy-backs, but no Gazette text was read for this).

---

## Q5. Offer for Sale (OFS) through the stock-exchange mechanism

### Finding (R7, SEBI circular SEBI/HO/MRD/MRD-PoD-3/P/CIR/2023/10, 10 Jan 2023; in force *"from 30th day of issuance"*, ¶C.1; rescinds the 2012–2018 OFS circulars, ¶C.2)
- ¶1.10 *"'T day' is first day of OFS."*
- ¶5.5.2 *"On the commencement of OFS on T day only non-retail investors shall be permitted to place their bids."*
  ¶5.5.3 *"The retail investors shall bid on T+1 day."*
- ¶7.2 *"Minimum 10% of the offer size shall be reserved for retail investors. For this purpose, retail investor shall
  mean an individual investor who places bids for shares of total value of not more than INR 2 lakhs aggregated across
  the exchanges."*
- ¶5.6 (sub-clause f, following ¶5.6.3) *"Bidding by retail investors on T+1 Day shall be based on the cut-off price determined in the non-retail
  category."* ¶5.4.1 *"Seller may offer discount to retail investors."*
- ¶6.2 *"In respect of bids in the retail category, clearing corporation shall collect margin to the extent of 100% of
  order value in cash or cash equivalents. Pay-in and pay-out for retail bids shall take place as per normal secondary
  market transactions."*
- ¶8.2 *"Settlement shall take place on trade for trade basis. For non-institutional orders or bids and for
  institutional orders with 100% margin, settlement shall take place on T+1 day."* ¶8.3 *"Settlement for bids received
  on T+1 day shall be carried out as per the existing rules for secondary market transactions."* ¶8.4 *"Funds collected
  from the bidders who have not been allocated shares shall be released after the download of the obligation."*
  ¶8.5 *"The direct credit of shares shall be given to the demat account of the successful bidder provided such manner
  of credit is indicated by the broker or bidder."*
- Later OFS circulars found by search only (not read): SEBI/HO/MRD/MRD-PoD-3/P/CIR/2024/6 (23 Jan 2024, employee
  category) and …/2024/82 (14 Jun 2024) — SECONDARY report; and a master circular of 16 Oct 2023 (SECONDARY).

### What it means for the app's design
- For the **buyer**, an OFS allotment is an ordinary exchange purchase: an order, a trade, a contract note, pay-in and
  pay-out "as per normal secondary market transactions". It should go through the normal V2 trade flow, priced as a
  trade. The only differences are the allotment (bid ≠ fill, possibly proportional) and the retail discount, both of
  which are already the trade's price and quantity. **No corporate-action handling needed**; it is not a tender event.
- The **seller** in an OFS is a promoter / large holder — not this app's user case.

### Open points
- Whether a broker's tradebook marks OFS fills distinctly (segment or series code) is BROKER-class, not researched.
- The 2024 employee-OFS circulars were not read.

---

## Q6. Tax of buy-back receipts in the shareholder's hands

All from Gazette copies. Page numbers are the PDF pages (which match the Gazette's printed pages for these Acts).

### Finding

**(a) Company-level tax extended to listed shares from 5-7-2019, with the holder exempt:**
- G2 (F(No.2)A 2019) s.36, p.21: *"In section 115QA of the Income-tax Act, in sub-section (1), the brackets and words
  '(not being shares listed on a recognised stock exchange)' shall be omitted with effect from the 5th day of July,
  2019."*
- G2 s.6(V), p.11: *"in clause (34A), the brackets and words '(not being listed on a recognised stock exchange)' shall
  be omitted with effect from the 5th day of July, 2019."* (s.10(34A).)
- G3 (TLA 2019) s.7, p.6: proviso inserted to s.115QA(1), *"deemed to have been inserted with effect from the 5th day of
  July, 2019"*: *"Provided that the provisions of this sub-section shall not apply to such buy-back of shares (being the
  shares listed on a recognised stock exchange), in respect of which public announcement has been made on or before the
  5th day of July, 2019 in accordance with the provisions of the Securities and Exchange Board of India (Buy-back of
  Securities) Regulations, 2018 …"*
- G4 (FA 2016) s.58, p.29: s.115QA Explanation amended w.e.f. 1-6-2016 (buy-back under *"any law for the time being in
  force relating to companies"*; issue price *"determined in the manner as may be prescribed"*) — company side only.

**(b) From 1-10-2024 the holder is taxed as on a dividend, and the capital-gains consideration is nil** — G5
(F(No.2)A 2024, No. 15 of 2024, 16 Aug 2024):
- s.3(a), p.17: *"in clause (22), with effect from the 1st day of October, 2024,–– (I) after sub-clause (e) and before
  the long line, the following sub-clause shall be inserted, namely:–– '(f) any payment by a company on purchase of its
  own shares from a shareholder in accordance with the provisions of section 68 of the Companies Act, 2013;'; (II) in
  the long line, clause (iv) shall be omitted"*.
- s.4(d), p.19: *"in clause (34A), the following proviso shall be inserted with effect from the 1st day of October,
  2024, namely:–– 'Provided that this clause shall not apply with respect to any buy back of shares by a company on or
  after the 1st day of October, 2024.'"*
- s.18, p.22: s.46A, proviso inserted *"before the Explanation, with effect from the 1st day of October, 2024"*:
  *"Provided that where the shareholder receives any consideration of the nature referred to in sub-clause (f) of
  clause (22) of section 2 from any company, in respect of any buy-back of shares, that takes place on or after the 1st
  day of October, 2024, then for the purposes of this section, the value of consideration received by the shareholder
  shall be deemed to be nil."*
- s.24(c), p.24 (already in the repo): s.57 *"Provided further that no deduction shall be allowed in case of dividend
  income of the nature referred to in sub-clause (f) of clause (22) of section 2."*
- s.39, p.30: s.115QA(1) *"Provided further that the provisions of this sub-section shall not apply in respect of any
  buy-back of shares, that takes place on or after the 1st day of October, 2024."*
- s.52, p.42: s.194 (TDS on dividends) — *"after the word, brackets and letter 'sub-clause (e)', the words, brackets and
  letter 'or sub-clause (f)' shall be inserted with effect from the 1st day of October, 2024."*

**(c) TY 2026-27 under the Income-tax Act, 2025, as enacted (G6):**
- s.2(40)(f), p.11: *"any payment by a company on purchase of its own shares from a shareholder as per section 68 of the
  Companies Act, 2013"* (dividend).
- s.69(1), p.109: *"If a shareholder or a holder of other specified securities receives any consideration from any
  company for the purchase of its own shares … the difference between the cost of acquisition and the value of
  consideration so received shall be deemed to be the 'Capital gains' arising to such shareholder …"*; s.69(2): *"If
  the shareholder receives any consideration of the nature referred to in section 2(40)(f), from any company in respect
  of buy-back of shares, then for the purposes of this section, the value of such consideration shall be deemed to be
  nil."*

**(d) …as amended by the Finance Act, 2026 (G7, No. 4 of 2026, 30 Mar 2026; s.1(2)(a): *"sections 2 to 129 … shall
come into force on the 1st day of April, 2026"*):**
- s.35(b)(A), p.41: in s.2 of the Income-tax Act, 2025, *"in clause (40),–– (A) sub-clause (f) shall be omitted"*.
- s.42, p.42: s.69(2) and (3) of the 2025 Act substituted: *"(2) In respect of capital gains referred to in
  sub-section (1), where a company purchases its own shares or other specified securities in accordance with the
  provisions of section 68 of the Companies Act, 2013 and the shareholder or holder of other specified securities is a
  promoter, the aggregate income-tax payable on such capital gains shall be–– (a) the income-tax payable on such
  capital gains in accordance with the provisions of this Act; and (b) an additional income-tax …"* at, for a promoter
  that is a domestic company / other than a domestic company: short-term (s.196) *2% / 10%*; long-term (s.197 or
  s.198) *9.5% / 17.5%*. (3)(a) "promoter" for a listed company *"shall have the same meaning as assigned to it in
  regulation 2(k) of the … (Buy-Back of Securities) Regulations, 2018"*.

**Resulting eras (by hand, from the quotes above):**

| Buy-back of listed shares | Holder's treatment | Basis |
|---|---|---|
| PA on or before 5-7-2019 | Not under s.115QA (TLA 2019 proviso); s.10(34A) then excluded listed shares → ordinary capital gains under s.46A | G2, G3; **s.46A's own text not read from a Gazette** |
| PA after 5-7-2019, buy-back before 1-10-2024 (Bajaj, Mar 2024) | Company pays s.115QA tax; holder's income exempt under s.10(34A) | G2 ss.6(V), 36; G5 ss.4(d), 39 by contrast; **s.10(34A) and s.115QA base text not read from a Gazette** |
| Buy-back on or after 1-10-2024 (TY 2024-25 H2, TY 2025-26) | Whole payment a dividend (s.2(22)(f)), Other Sources, no deduction, TDS u/s 194; for capital gains the consideration is nil → loss equal to cost of the shares bought back | G5 ss.3, 4(d), 18, 24(c), 39, 52 |
| TY 2026-27 onward (from 1-4-2026) | Capital gains: consideration − cost (2025 Act s.69(1)); no deemed dividend; a promoter pays an additional tax | G6 s.69(1); G7 ss.35(b), 42 |

### What it means for the app's design
- Tax follows the **buy-back's date and the holder's status (promoter or not)**, both facts on the event; the regime
  boundaries (5-7-2019, PA date for the TLA proviso, 1-10-2024, 1-4-2026) are tax-year rule data, never Java.
- The app must keep **consideration** and **cost of the accepted shares** per tender, because 2024-26 splits them
  (dividend income = consideration; capital loss = cost), 2026-27 nets them, and 2019-24 exempts the holder.
- The ITR cell for s.2(22)(f) already exists (\`OS_DIVIDEND_2_22_F.json\`); \`coverage.json\` has s.46A and s.115QA
  as \`DEFERRED\`.

### Additional base texts read for W-540n2b
- Finance Act, 1999, Act 27 of 1999, in *Acts of the Parliament of India, 1999* (D-215; DjVu SHA-256 `b7968a3121b948b450deafe496880049b6bd40b074693c234eee2ae5316af83c`): s.3(d), printed p.78, inserted the former exclusion in s.2(22)(iv); s.33, printed p.92, inserted s.46A from 1 April 2000. The rendered pages were checked as recorded in the approved W-540n2a plan.
- [Tamil Nadu Government Gazette reprint of Finance Act, 2013](https://stationeryprinting.tn.gov.in/extraordinary/2013/248-Ex-IV-4.pdf), SHA-256 `64701d20abd832860efbd3267b12c8e04eba64bf0e26bc2b59cc71f40849a2f6`: s.5(V), pp.431 and 433, inserted s.10(34A); s.31, pp.444–445, inserted s.115QA. See the approved W-540n2a plan for the read and effective dates.

### Open points
- **When a buy-back "takes place"** (acceptance, settlement or extinguishment date) is not defined in the text read;
  it decides which side of 1-10-2024 an offer straddling that date falls. NOT FOUND.
- Tax of open-offer and delisting proceeds (Q4) not researched.

---

## Cross-cutting design notes (for W-540)

1. **Event, not trades.** A tender is one corporate event (type carried as itself: BUYBACK_TENDER, OPEN_OFFER,
   DELISTING) with offer price, record date (buy-backs only), tendering window, settlement date and outcome; the
   holder's facts are tendered and accepted quantities. Only the **accepted** quantity is a disposal, on the settlement
   date, at the offer price.
2. **A broker's "return" BUY is never a re-acquisition.** Since 15-10-2021 (PA date) the unaccepted shares are only
   released from a lien (R4 ¶3); before that they came back as the same holding (R3 ¶3). Either way the original
   lot's cost and acquisition date stand. The Fyers pair is therefore one event: tender 1, accepted 0 or 1.
3. **OFS is a trade**, not an event: treat as a normal exchange purchase (R7 ¶¶6.2, 8.2–8.3).
4. **Tax is era- and status-dependent rule data** (Q6 table), keyed on the event's date and the holder's promoter status.
