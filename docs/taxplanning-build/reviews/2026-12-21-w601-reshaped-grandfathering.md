# W-601 findings — the 31-Jan-2018 value of a pre-2018 lot reshaped later (2026-12-21)

For `plans/W-601.md (tag docs-history-m6)` (tag docs-history-m6) (D-1503), step R1. Source: the Income-tax Act, 2025, egazette 2025/265620 (572 pages, sha256 `7acfb16f…017c`),
downloaded 2026-12-21 for W-599 and read here with pypdf. Gazette copy; verbatim quotes. The 1961 counterparts (TY 2025-26) are not yet
read from a Gazette or Acts-volume copy (R1b below).

## What the text says

| # | Provision (2025 Act) | Page | Verbatim |
|---|---|---|---|
| 1 | s.90(7) | 135 | *"cost of acquisition", subject to sub-sections (9)(a) and(b), in relation to a long-term capital asset, being an equity share in a company … acquired before the 1st February, 2018, shall be higher of— (a) the cost of acquisition of such asset; and (b) lower of— (i) the fair market value of such asset; and (ii) the full value of consideration received or accruing as a result of the transfer of the capital asset."* |
| 2 | s.70(1)(f) — not a transfer | 109 | *"by a shareholder, in a scheme of amalgamation, of a capital asset being a share or shares held by him in the amalgamating company, if— (i) the transfer is made in consideration of allotment to him of any share or shares in the amalgamated company …; and (ii) the amalgamated company is an Indian company"* |
| 3 | s.70(1)(k) — not a transfer | 110 | *"of shares by the resulting company or issue of shares by such company, in a scheme of demerger to the shareholders of the demerged company, if the transfer or issue is made in consideration of demerger of the undertaking"* |
| 4 | s.73(1) Table Sl. 2 — cost | 119 | *"Capital asset, being a share or shares in an amalgamated company which is an Indian company that became the property of the assessee in consideration of a transfer referred to in section 70(1)(f)."* → *"The cost of acquisition to him of the share or the shares in the amalgamating company."* |
| 5 | s.73(1) Table Sl. 14, 15 — cost | 121 | Sl. 14 *"Shares in the resulting company as a result of demerger"*: *"X = A x B / C"* (A cost of the demerged-company shares, B net book value of assets transferred, C net worth before demerger). Sl. 15 *"Original shares held by the shareholder in the demerged company"*: *"The cost of acquisition of such original shares as reduced by the amount so arrived at under serial number 14."* |
| 6 | s.2(101)(c)(B) — holding period | 20 | *"there shall be included the period for which–– … (II) the share or shares in the amalgamating company were held by the assessee, for a capital asset being a share or shares in an Indian company, which becomes the property of the assessee in consideration of a transfer referred to in section 70(1)(f); (III) the share or shares held in the demerged company were held by the assessee, for a capital asset being a share or shares in an Indian company, which becomes the property of the assessee in consideration of a demerger"* |

**No notification can settle it.** Neither s.90(7), (8) nor 1961 s.55(2)(ac) (FA 2018 s.22, read 2026-12-21) gives any power to notify, so no
Gazette notification under them exists to find; R1's notification search is moot. Only CBDT circulars or FAQs could speak, and they are not
Gazette documents (R2).

## Reading, case by case

- **Demerger — the original share (e.g. the demerged company's own share, bought before 2018).** The same asset, still "acquired before the
  1st February, 2018": s.90(7) applies on its own terms. Its cost is Sl. 15's reduced cost; its fair market value is its own price on 31-1-2018
  (row 1, s.90(8)(b)(i)). The text gives no adjustment of that 2018 price for the demerger. **Open:** whether the 2018 price is used whole
  against a reduced cost.
- **Demerger — the resulting company's share** and **merger — the amalgamated company's share.** Acquired on allotment, after 2018. The
  holding period reaches back (row 6), but s.90(7) turns on when the asset was **acquired**, not how long it was held. Its cost is Sl. 14 / Sl. 2:
  the old shares' "cost of acquisition" (rows 4, 5). **Open:** whether that phrase brings in the old shares' grandfathered cost under s.90(7),
  which defines "cost of acquisition" "for the purposes of sections 72 and 73" — s.73 being where Sl. 2 and Sl. 14 sit.
- **The other conversion actions** (`CONSOLIDATION_WITH_CASH`, `SCHEME_MERGER`, `SEGREGATED_PORTFOLIO`, `RIGHTS_ENTITLEMENT`,
  `PARTLY_PAID_CALL`) are not read here.

## The readings for the owner's ruling (C cost, V the old share's 31-1-2018 value, S the sale; new share counts as the app holds them)

- **(a) Literal.** A share allotted after 2018 is not "acquired before" 1-2-2018: cost = C (Sl. 2 / Sl. 14), no grandfathering. A demerged
  original keeps s.90(7) with its own 2018 price against its reduced cost.
- **(b) The new share's own 31-1-2018 price.** Not supported by the text: s.90(7) never reaches a share acquired after 2018.
- **(c) Carried.** Sl. 2 / Sl. 14's "cost of acquisition" of the old shares is read as s.90(7) defines it: max(C, min(V, S)) on the old shares,
  carried (split as Sl. 14 / 15 split the cost for a demerger).
- **(d) Refusal stays** until a source settles (a) against (c).

(a) and (c) are both arguable on the words; nothing read so far chooses between them.

## Ruling (D-1506, 2026-12-21)

The owner ruled **(d)**: W-586d's refusal naming the action stays. W-601b reopens the choice between (a) and (c) when a CBDT circular, a
Gazette text or a decided case settles it. R1b and R2 below were not taken.

## Not taken

- **R1b:** the 1961 counterparts for TY 2025-26 — s.47(vii), (vid), s.49(2), (2C), (2D), s.2(42A) Explanation 1 — from a Gazette or Acts-volume
  copy (Finance (No. 2) Act, 1999 for the demerger clauses; Commons volumes, accepted by D-215).
- **R2:** the owner says whether CBDT's 2018 FAQ counts as a source.
- **R4 — answered 2026-12-21 (prod, `w601-reshaped-lots.sh`, read-only):** no merger or demerger after 2018-01-31 touches a stock the owner
bought before 2018-02-01 (0 rows); the 7 demerger lots held (KWIL ×5, TMCV ×2) date from 2024-04-12 to 2025-05-28; no sale of a reshaped
pre-2018 lot (0 rows). W-601 changes none of the owner's figures.
