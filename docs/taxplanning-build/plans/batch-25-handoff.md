# Batch 25 — hand-off to the builder (W-599; 2026-12-21; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it, and the repository's `CLAUDE.md` engineering standards apply. Build **only** `plans/W-599.md`
(D-1494, C1 – C5). **Start only on the m1.40 branch, after PR #135 (m1.39) is merged into master** (owner, D-1496): W-599 ships with m1.40. Not approved: W-599b, W-600, W-601.

**Before you start:** the m1.40 branch from master after PR #135's merge, `git status` clean except `AGENTS.md` and `.DS_Store`. Read `plans/W-599.md`,
D-1494 and `sources/2026-12-21-unlisted-on-31-jan-2018.md`. Maven and Docker as in batch 24.

**Build**
- **C1:** `SaleValuationBasis` (`:46-48`) stops marking a `NOT_LISTED` date unavailable; the bucket carries the fact that its instrument was not
  listed on that date (find how W-586d carries a value per date to the engine and carry this beside it — a fact, no value).
- **C2:** `GrandfatheredCost` / `CapitalGainsGrandfathering`: when the bucket is stated not listed on the version's `valuedOn`, the value is
  cost × CII(indexed-to year) ÷ CII(financial year of `capitalgains.acquired.on`), from `RS` of `RATE-CG-COST-INFLATION-INDEX` (find how
  `RS-CG-INDEXED-COST` reads it and reuse that path). The indexed-to year `2017-18` is a new field on the definition in both versions'
  JSON, never a Java constant. Then the existing max / min. Round as the engine rounds the existing value; if no rounding rule covers it, stop (R13).
- **C3 / C4:** the indexed value only for acquisition `PURCHASE` or `ESOP`, acquired on or after 2001-04-01 (a date in the rule data), with an
  `EXACT` date bound. Every other not-listed bucket refuses the year with a notice naming W-599b and the reason (mode, pre-2001, or bounded date),
  by the same refusal path a missing value uses today.
- Each version's `_note` / `introducedBy` quotes the clause verbatim from the sources file (row 1 for 2025-26, row 3 for 2026-27).
- **C5:** relock both packs (`rulepack-lock-recompute`: throwaway checksum test, deleted after); bump each law version once; grep
  `backend/src/test` (java and resources) for the old versions and checksums and update only those strings.
- **The pack review (D-1497, D-1500):** regenerate `docs/taxplanning-build/reviews/pack-review-2025-26-to-2026-27.md` with
  `./mvnw test -pl backend -Dtest=PackReviewTest -Dpack.review.write=true`, read its diff, and list in the report every line that moved — it
  must change only `CG-COST-GRANDFATHER` and the cost-inflation reads W-599 adds; anything else, stop (R13). Then run `PackReviewTest` without the flag.

**Tests (hand figures, from the plan):** 107.09 / 42.91 (both years); 1.97; 0 (cap at ₹104); −10 (floor); ESOP 42.91; refused: 2000-05-01,
"on or before", `GIFT`; `QUOTED_HIGH` unchanged.

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- Test-only fixes are yours (D-1454), listed in the report; never change an expected value except the relock's version and checksum strings.
- Run and paste **every** class's "Tests run" line in full: your new test classes, the W-586d test classes (find them: `git show --stat` of
  W-586d's build commit), `SaleValuationBasisTest` if it exists, `RulePackLoadTest`, `PackJsonTest`, `PackReviewTest`, `WealthLensModulithTest`,
  `ArchitectureTest`, every class the relock grep finds, and `./mvnw validate`. Name classes; no package globs; **no full tier, no `-Pbenchmark`.**
- **Bite:** drop the indexed branch → the first test is refused. Revert byte for byte and paste the failure.
- Do not commit. Report "W-599 built" with the files changed, every test line, the bite and any test-only fixes.

## R13 answer (D-1502, 2026-12-21) — supersedes "W-586d's tests unchanged" for the one test named below

**agy's stop (both checked):**
- **The refusal test:** `GrandfatheredCapitalGainsTest.compute_whenTheHistoricObservationIsNotListed_refusesTheUnlistedCostCase` (`:116-123`) asserts the very refusal W-599 removes. It is a `PURCHASE` of INFY on `BOUGHT`, an exact date in FY 2016-17, `NOT_LISTED` on 2018-01-31, bought ₹100, sold ₹200. The plan's "W-586d's tests unchanged" was wrong for this one test.
- **The synthetic pack:** `rulepacks-synthetic/timeline/law/rules/CG-COST-GRANDFATHER.json` is generated from the shipped timeline by `docs/taxplanning-build/tools/w146_synthetic_pack.py` and checked by `SyntheticPackGeneratorTest` and `SyntheticPackTest`. W-586d (`3b5f8ccb`) regenerated it and its three locks; W-599 must too.
- **Rounding:** agy confirms `CapitalGainsIndexation` (`:87`) rounds with `Money.scaledBy`, which matches every hand figure.

**Answer 1 — the test changes with the law it guards**
- Rename it `compute_whenTheHistoricObservationIsNotListed_indexesTheCost`. It now expects a gain of **₹96.97**, worked by hand: CII 2016-17 = 264 and 2017-18 = 272 (`RATE-CG-COST-INFLATION-INDEX`). Value = 100 × 272 ÷ 264 = 103.0303 → ₹103.03. Cost = max(100, min(103.03, 200)) = ₹103.03. Gain = 200 − 103.03 = ₹96.97.
- Add beside it `compute_whenANotListedLotWasAGift_refusesNamingW599b`: the same sale with acquisition `GIFT` is refused, naming W-599b. This keeps a refusal test in W-586d's class.
- This answer allows exactly this one expected value to change; every other expected value stays as the hand-off says.

**Answer 2 — regenerate the synthetic pack**
- Run `python3 -I docs/taxplanning-build/tools/w146_synthetic_pack.py .`, then write the three locks by the steps in that file's docstring: the throwaway `ZzSyntheticSpikeTest`, run, then deleted.
- List in the report every file under `rulepacks-synthetic/` that changed. Only `CG-COST-GRANDFATHER.json` and the three locks may change; anything else, stop.
- Add `SyntheticPackGeneratorTest` and `SyntheticPackTest` to the run list.

Report as before, adding the `rulepacks-synthetic/` file list.
