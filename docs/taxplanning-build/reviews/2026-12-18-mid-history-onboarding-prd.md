# PRD — Starting mid-history: any slice, any order

Status: **approved as recommended** (owner, 2026-12-18, D-1415). Items: W-586a – g (phases 1 – 2), W-587 – W-591 (phase 3, sources). Code claims cite files read on
2026-12-18; anything not re-checked is marked *unverified*. Web claims (layer 0) are from searches that day, mostly secondary.

## 1. Problem

The product assumes a user uploads **from their first trade**. A launch user has 5 – 20 years across several brokers and will
try the product with a slice ("FY 2023-24 from Zerodha"), then may backfill in any order (2016, then 2015, then 2014 …). A
slice holds sales of shares bought before it, buys of shares sold after it, and corporate actions on shares the app has never
seen. Today the first orphan sale refuses the whole file — the default case for a trial user, not an edge case.

## 2. Goals and non-goals

- **G1** Start from any date, per broker and holder; correct figures for everything the slice supports.
- **G2** Upload in **any order**; the result depends only on the facts, never on the order they arrived.
- **G3** Every figure says what it rests on; degrade per figure, never silently wrong, never refuse a whole file for history it lacks.
- **G4** Corporate actions right for shares held from before a slice.
- **Non-goals:** price history on past dates (XIRR since a slice start); open F&O positions carried in; any legal threshold
  (12/24 months, 31-Jan-2018) in portfolio code — those stay tax-year rule data (CLAUDE.md §4).

## 3. The layers

Each layer takes only what the one before it publishes. A case belongs to the first layer that can decide it.

| Layer | Owns | Key idea |
|---|---|---|
| L0 Sources | where history comes from | a ladder: what was held (depository) + at what price (broker, contract notes) |
| L1 Intake | files and rows | a row the app cannot place yet is **held**, never a reason to refuse the file |
| L2 Facts | trades, openings, movements, actions as stated | stored as the user or file states them; no derived labels |
| L3 Coverage | which periods are complete | **islands** per broker and holder; **openings as checkpoints** |
| L4 Derivation | lots, sale rows, P&L | always the **date-ordered replay** of the facts; a late fact rebuilds its key |
| L5 Figures | what screens show | every figure carries its **basis** |
| L6 Tax | the year's computation | consumes basis; refuses what it cannot compute; flags filed years |
| L7 Experience | journeys and screens | timeline, gap prompts, suggested openings, reset |

## 4. What exists today

| Fact | Where |
|---|---|
| A sale with no lot before it is refused: "Not enough DELIVERY holdings of X to sell" | `PortfolioService.java:385-393` |
| One failing row refuses the whole file (D-1057 C3a) | DECISIONS.md:1042 |
| The import start is set once; earlier rows are refused; a change is a runbook correction | `BrokerImportStartService.java:17-20, 36-40` |
| Trades before the first rate card import unpriced, `NO_SCHEDULE` (D-1057 C9a) | DECISIONS.md:1042 |
| A trade dated before later entries rebuilds its key by date-ordered replay, taking performed actions by ex-date | `LateTradeRebuild.java:24-34` |
| …but for most rebuild refusals the trade stands as recorded | `LateTradeRebuild.java:28-31` |
| Replay handles credits with stated cost, and transfers keeping the original acquisition date, sellable from the transfer date | `HoldingReplay.java:56-59` |
| Rebuild records each historical change as a correction | `HoldingCorrectionService.java:24-27`, `HoldingRebuild.java:38-44` |
| Due splits, bonuses and demergers apply before a trade is recorded | `DueCorporateActions.java:13-16` |
| A broker holdings statement is compared with open lots, never stored | `HoldingsReconciliationService.java:51-59` |
| Pending trades are ordered per holding key | `PendingTradeService.java:127` |
| Movement reasons: IPO, ESOP, own-account transfer, gift, family transfer | `MovementReasonCode.java:10-24` |

## 5. Personas and journeys (L7 detail in §13)

- **P1 Trial user** — one year's tradebook "to see what it does".
- **P2 Tax-season user** — needs one financial year's gains; history only as far as the lots sold require.
- **P3 Full tracker** — 20 years, 3 brokers, transfers between them; recent years first, backfills in any order over weeks.
- **P4 Fund holder** — a CAMS/KFintech CAS with the folio's whole history.

---

## 6. L0 — Sources

| Source | Proves | Misses | In the app |
|---|---|---|---|
| Broker tradebook | trades with price | years past broker retention; closed accounts | Zerodha, Upstox, Fyers |
| Contract notes (user's email) | the legal trade record: price, charges | a machine layout (PDF per broker) | no |
| Depository statement (CDSL Easiest / NSDL, CAS) | quantities, dates, action credits, transfers, across brokers | prices | no |
| CAMS / KFintech detailed CAS | fund transactions with price; guides say a period from 1987/1990 can be chosen (secondary) | shares | no |
| Broker holdings statement | today's quantity, the broker's average | acquisition dates | compared only |
| Past ITR capital-gains schedules | what the user declared per sale | lots still held | no |
| AIS | sales by year | actual price — depository debits are valued at an estimated price (secondary) | tax side only (`taxplanning/compute/DepartmentFigures*`) |
| Share certificates / registrar records | pre-demat and inherited holdings | a trade record | no |
| Exchange bhavcopy, 31-Jan-2018 | grandfathering price data (admin-side) | — | no |

- **S-1** Brokers keep books at least five years (SEBI Stock Brokers Regulations reg. 18 — secondary, verify), so older
  years may only exist in contract notes or the depository.
- **S-2** NSDL e-CAS emails are viewable for 12 months (secondary); how far back a depository regenerates is not confirmed.
- **S-3** AIS is a cross-check, never a cost.

**User ladder:** (1) broker tradebook as far back as it goes → (2) depository statement for quantities, gaps, transfers →
(3) contract notes or own records for older prices → (4) AIS and past ITRs as cross-checks.
**Importers by value:** CAMS/KFintech CAS → depository transaction statement → contract notes. Each needs real samples first.

## 7. L1 — Intake

**Principle:** a well-formed row is always accepted; a row the app cannot place yet is **held** with its reason. Whole-file
refusal stays only for malformed rows.

| # | Case | Today | Proposed |
|---|---|---|---|
| I-1 | Sale with no holding before it | whole file refused | row held "no holding before this sale" (L4 H-1) |
| I-2 | File earlier than the import start | refused | accepted as a new island (L3) when no hand entry exists for that key before the new date (C4) |
| I-3 | Same file uploaded twice | upload key matches identical rows (D-1063) | unchanged; test it |
| I-4 | Overlapping files (calendar 2016 and FY 2016-17) | identical broker rows match (D-1063) | test it; each trade once |
| I-5 | Hand entry and broker row of one trade | held for the owner's answer (D-1063); start kept for this (D-1067) | unchanged inside a hand-entered period |
| I-6 | Old symbols, renames, ISIN changes in old files | alias registry (`InstrumentAliasService`) | an unresolved row is held, not a file refusal |
| I-7 | Trades before the first rate card | `NO_SCHEDULE` (C9a) | keep the entered charges as cost — *code path to verify* |
| I-8 | Row before a performed split / bonus / demerger | rebuilt; refused only when the rebuild refuses (`LateTradeRebuild`) | in a backfill, held instead of refused (L4 H-7) |
| I-9 | A 20-year file | *unverified* whether rebuilds batch | one rebuild per key per file (C11) |
| I-10 | Intraday rows | no holding made (`PortfolioService.java:175, 183`) | unchanged |

## 8. L2 — Facts

**Opening position** — "on date D I held Q", stated per lot where known:
- acquisition date: exact, or a bound "on or before X" (a fact; L6 decides whether it is enough);
- cost: stated total, or **unknown**;
- how acquired: purchase, bonus, split, demerger child, IPO, ESOP, gift, transfer-in (reuse `MovementReasonCode` meanings);
- source: hand, holdings statement, CAS.

Modelled as a credit dated D carrying an acquisition date distinct from its credit date — the shape replay already supports
for transfers (`HoldingReplay.java:58-59`).

**As-of rule:** an opening is the holding **after** every action with ex-date on or before D; those actions never apply to it.

| # | Case | Proposed |
|---|---|---|
| F-1 | User knows only total quantity | one aggregate lot with a date bound (C2) |
| F-2 | Cost unknown | allowed; basis `UNKNOWN_COST` (C3) |
| F-3 | Lot from a bonus | cost nil, date = allotment |
| F-4 | Lot from a split | original date, total cost unchanged |
| F-5 | Lot from a demerger | inherited date, apportioned cost |
| F-6 | Stated quantity looks pre-action (e.g. bonus just before D) | warning only, never a change |
| F-7 | Holdings statement as the opening | only for D = today; earlier D refused with "start today" offered; dates need a bound; basis `STATED_OPENING` |
| F-8 | Shares moved in from another broker | opening with transfer-in facts (custody transfer exists, W-525b) |
| F-9 | Physical or inherited shares | opening with previous-owner facts (`PropertyPreviousOwner` exists for property — *reuse not checked*) |
| F-10 | Any legal threshold | never here; L2 publishes dates and amounts only |

## 9. L3 — Coverage

**Islands:** each uploaded period is an island per {broker, holder}. An island needs an opening only for the keys whose sales
go below zero inside it. No buy is matched to a sale across an uncovered gap.

**Openings as checkpoints:** when coverage becomes continuous up to an opening's date D, the derived holding at D (after
actions with ex-date ≤ D) is compared with the stated Q.

| # | Case | Proposed |
|---|---|---|
| K-1 | Derived = stated at a junction | opening retired; later sales use real lots; corrections recorded |
| K-2 | Derived ≠ stated | that key does not merge; user finds the missing trade/transfer or keeps a residual opening (C10); other keys merge |
| K-3 | Gap between islands (FY20 and FY23 only) | holdings passing through it marked "unverified since"; reconciliation is the cure |
| K-4 | Backfill into an island's start | the island grows; its opening is re-checked at the new start |
| K-5 | Backfill that explains an opening only in part | partial retire is never automatic; shown as K-2 |
| K-6 | Double counting (opening + the real buys it stood for) | impossible by construction: an opening is either checked and retired or kept, never added to real lots — the riskiest path, a red test per branch |
| K-7 | Suggested openings | from held sales: "you held at least 150 INFY on 2020-04-01"; confirmed by the user, never silent (C12) |

**Walk-through (INFY, Zerodha):**
| Step | Upload | Result |
|---|---|---|
| 1 | FY20-21 – FY24-25: sell 150 (2021), buy 50 (2022) | sale held; user confirms opening 2020-04-01: 150, on or before 2019-03-31, cost unknown → released, `UNKNOWN_COST` |
| 2 | 2016: buy 100 | island [2016]; 2021 untouched; gap 2017-01-01 – 2020-03-31 shown |
| 3 | 2015: sell 20 | island [2015 – 2016]; that sale held until an opening on 2015-01-01 covers it |
| 4 | 2017 – 2020-03: bonus 1:1 (2018) → 200, sell 50 (2019) → 150 | gap closed; 150 = 150 → opening retired; FY21-22 gain becomes a figure; correction recorded |

## 10. L4 — Derivation

**Principle:** lots, sale rows and P&L are always the date-ordered replay of L2's facts within L3's islands.

| # | Case | Proposed |
|---|---|---|
| H-1 | Sale fully before any lot | held as pending; released when an opening or backfill covers it (C1) |
| H-2 | Partly covered: 100 before, 50 bought in slice, sell 120 | the whole sale held; FIFO never runs on a wrong basis |
| H-3 | Opening or backfill arrives after later sales were recorded | key rebuilt; FIFO reorders; corrections recorded |
| H-4 | Action after an opening's date | applied by replay |
| H-5 | Action on or before an opening's date | never applied (as-of rule) |
| H-6 | Demerger on an unknown-cost opening | child cost unknown too |
| H-7 | Backfill row whose rebuild is refused | held, not left standing (today it stands, `LateTradeRebuild.java:28-31`) |
| H-8 | Buyback tender of opening shares | tender window logic as for any lot |
| H-9 | Rebuild cost | once per key per file; a `-Pbenchmark` case (10 years, 200 keys) (C11) |

## 11. L5 — Figures

Every lot, sale row and P&L line carries a basis: `COMPLETE`, `STATED_OPENING`, `UNKNOWN_COST` — published as a fact.

| # | Case | Proposed |
|---|---|---|
| V-1 | Unknown cost | value, unrealised P&L, XIRR for that instrument marked incomplete |
| V-2 | XIRR over a slice | only where every lot has a cost and date; labelled (no past prices — non-goal) |
| V-3 | Dividends on opening shares | correct once the opening gives the record-date quantity |
| V-4 | Wrong opening quantity | caught by holdings reconciliation (`HoldingsReconciliationService`) |
| V-5 | Held sales | listed with their reason and the fix ("add what you held on D") |

## 12. L6 — Tax

| # | Case | Proposed |
|---|---|---|
| T-1 | Sale with `UNKNOWN_COST` | the year refuses, naming the sale; never zero cost |
| T-2 | Acquisition date only bounded | the tax side decides from its versioned thresholds; undecidable → refuse naming the sale |
| T-3 | Acquired before 2018-02-01 | needs 31-Jan-2018 fair market value; engine has `FairMarketValueBasis` (*not read*); user enters it now, a seeded table later (C8) |
| T-4 | Backfill changes a past year | correction recorded; a year marked filed is flagged "your filed figures differ" (C5) |
| T-5 | AIS disagrees | shown as a difference; AIS never becomes cost (S-3) |

## 13. L7 — Experience

| # | Case | Proposed |
|---|---|---|
| X-1 | First upload | "412 recorded, 9 held: no holding before them" → "Add what you held on 2023-04-01", prefilled (K-7) |
| X-2 | Coverage timeline per broker and holder | islands, gaps, "upload 2017 – 2019 to cost 3 sales in FY 2021-22" |
| X-3 | Trial then abandon | reset per broker and holder, not account erasure (C7) |
| X-4 | Where to get older history | the L0 ladder, in the product |
| X-5 | Fund holder | CAS import as the "complete from day one" path (later item) |

---

## 14. Decisions for the owner

| # | Layer | Question | Recommendation |
|---|---|---|---|
| C1 | L4 | A sale with no holding before it | hold as pending (not refuse, not unknown-cost FIFO) |
| C2 | L2 | Opening granularity | per lot when known; aggregate with a date bound allowed |
| C3 | L2 | Unknown cost | allowed; marked; the tax year refuses |
| C4 | L1 | Import start vs backfill | may move earlier when no hand entry exists before the new date for the key |
| C5 | L6 | Backfill changes a past year | apply, correction row, flag a filed year |
| C6 | L2 | Actions before an opening's date | user states the post-action position |
| C7 | L7 | Trial clean slate | reset per broker and holder |
| C8 | L6 | 31-Jan-2018 values | user enters now; seeded table as its own item |
| C9 | L3 | One coverage start or islands | islands per broker and holder |
| C10 | L3 | Derived ≠ stated at a junction | hold that key only; find the trade or keep a residual opening |
| C11 | L4 | Rebuild cost of a long backfill | once per key per file, with a benchmark |
| C12 | L3 | Suggested openings | proposed and confirmed, never silent |

## 15. Phases

1. **Start anywhere** (W-586a – d, W-591): L1 held rows (I-1, I-6), L2 openings (F-1 – F-8), L4 held sales and release (H-1 – H-5), L5 basis, L6 T-1, T-2.
2. **Any order** (W-586e – g): L3 islands and checkpoints (K-1 – K-7), I-2, H-7, H-9, T-4, X-2.
3. **Better sources** (W-587 – W-590): F-7, CAS and depository importers, T-3 seeded data, X-5.

## 16. Success measures

- Any single year's tradebook as a first upload: every well-formed row recorded, zero whole-file refusals for history it lacks.
- The same facts uploaded in any order give the same lots, sale rows and P&L (a test that permutes upload order).
- No tax year computes on an unknown cost; every figure on screen shows its basis.

## 17. Risks

- Double counting at a junction (K-6) — red test per branch.
- Users stating pre-action quantities (F-6) — warned and reconciled, not preventable.
- Phase 1 touches intake, replay, pending trades, P&L and tax input — split into small items.
