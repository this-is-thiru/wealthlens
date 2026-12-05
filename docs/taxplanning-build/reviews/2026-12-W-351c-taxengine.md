# W-351c — the tax engine, read for the nine defect classes

Plan: `plans/W-351c.md` (C1a: a commit per slice; C2a: the packs read through their loaders and checks). Classes:
`plans/W-351.md`. Severities: S1 wrong stored data, S2 a wrong figure, S3 a refusal or noise, S4 a standard or latent
hazard. Paths are under `backend/src/main/java/com/thiru/wealthlens/taxengine/`.

## Slice S1 — money and the small vocabulary (read 2026-12-05)

**Read whole:**
- `rules/money` (`Money`, `Rate`, `AverageRate`), `rules/rounding/RuleRounding`;
- `rules/relief` (9 files), `rules/cap` (14 files);
- `rules/temporal` (10 files), `rules/id` (20 files), `rules/regime` (21 files).

**Checked and holding:**
- **Rounding once.** Every product and quotient is taken at `Money.CALC`'s twelve digits and rounded to paise once
  (`Money.java:33`, `Rate.java:36` – `:53`, `AverageRate.java:53` – `:59`).
  - `roundToMultiple` drops paise, then rounds at the row's round-up point (`Money.java:172` – `:179`).
  - Both the step and the round-up point are the row's data (`RuleRounding`).
  - Worked by hand: 1,234.99 at step ₹10, up from ₹5 → whole 1,234, left over 4 → 1,230.
- **Indian grouping.** `inIndianNotation` (`Money.java:110` – `:129`), worked by hand: 1234567 → head "1234" →
  "12,34" + ",567" = ₹12,34,567.
- **Caps.**
  - The slab ladder taxes each band's width up to the income (`SlabLadder.java:61` – `:73`), and its build-time
    check refuses a gap, an open middle band or a closed top band (`:98` – `:129`).
  - `LeastOf`: the first declared limb wins a tie (`:71` – `:80`).
  - `AggregateWithCeiling`: sub-caps first, then the ceiling, keeping each residue (`:58` – `:84`).
  - A population band is picked in descending order (`PercentOfBaseByPopulation.java:47`, `:56`).
  - A place in two bands is refused (`PercentOfBaseByLocation.java:47` – `:54`).
- **Reliefs.** The surcharge ladder takes the highest threshold below the income, in any order
  (`ThresholdLadderCeiling.java:18` – `:20`). Rebate marginal relief is the tax less the excess, floored at nil
  (`ExcessOverThreshold.java:19` – `:20`).
- **Age** is reached the day before the anniversary: `Period.between(born, taxYearEnd + 1)`
  (`TemporalContext.java:73` – `:75`).
- **The April – March year** is defined once and accepted by the law-in-code audit's G1 row
  (`reviews/2026-10-21-law-in-code-audit.md:80`).
- **No law in Java** in these packages beyond the audit's accepted rows.
- **Ids:** each type checks its own pattern when it is built (`Identifiers.require`).

### C-1 · S4 · classes 2 and 9 — a pack can state a deadline the engine always refuses → W-489

- **Where:**
  - `RegimeJson.java:145` – `:147` loads `DueDateUnder`.
  - `TaxCalculator.java:206` refuses it at use, since W-389b (D-1148) made `ReturnDueDate` the only deadline it
    reads.
  - No shipped pack states `DueDateUnder`; only the `rulepacks-broken` fixtures and tests do.
- **Input → wrong output:** a pack that states `DueDateUnder` loads and passes its checks. The first election
  deadline asked of it then fails with `IllegalStateException`, a 500.
- **Fix:** remove the variant, or refuse it at load.

### C-2 · S4 · class 9 (fail fast at the boundary) — a validity window may end before it starts → W-489

- **Where:** `Validity.Between` and `Validity.Retrospective` do not compare `to` with their start
  (`Validity.java:24` – `:31`, `:55` – `:69`). `DateRange` does (`DateRange.java:21` – `:24`), but only
  when `window()` is called.
- **Input → wrong output:** a row with `"from": "2026-04-01", "to": "2025-03-31"` loads (`ShapeJson.java:59` –
  `:61`). It is in force on no day, so the rule reads as "no version in force" (`NoRuleVersionException`) at
  computation time, not as a pack error at load.

### C-3 · S4 · class 9 → W-489

Fully qualified names written inline, as W-389d removed from `TaxCalculator`:
- `java.util.Optional` in `ContinuationPolicy.java:19` – `:60` and `InvalidationPolicy.java:20` – `:59`;
- `java.util.Set` in `PipelineSpec.java:33`;
- `java.util.EnumMap` in `TemporalContext.java:85`;
- `…condition.ConditionContext` in `BindingSpec.java:68`.

### Noted, not placed (S1)

None.
