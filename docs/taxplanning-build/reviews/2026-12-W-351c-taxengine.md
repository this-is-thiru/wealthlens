# W-351c — the tax engine, read for the nine defect classes

Plan: `plans/W-351c.md` (tag docs-history-m6) (C1a: a commit per slice; C2a: the packs read through their loaders and checks). Classes:
`plans/W-351.md` (tag docs-history-m6). Severities: S1 wrong stored data, S2 a wrong figure, S3 a refusal or noise, S4 a standard or latent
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

## Slice S2 — conditions and definitions (read 2026-12-05)

**Read whole:**
- `rules/condition` (37 files), `rules/definition` (66 files);
- `rules/component` (11 files), `rules/declaration` (2), `rules/registry` (9);
- `rules/catalogue` (23 files), `rules/reason` (`Reason`, `ReasonFact`, `ReasonCodes`).

**Checked and holding:**
- **Conditions fail loudly.** A missing age, node value, item fact, declaration, house count or return fact throws,
  naming it (`ConditionContext.java:146` – `:189`, `ItemFacts`, `Declarations`, `ReturnFacts`). `Not` negates
  the answer, never the failure. An empty `AllOf` or `AnyOf` is refused.
- **A part with no gain reads as nil,** as `ReturnFacts` documents (`CapitalGainsPartAtMost.java:23`).
- **String vocabularies match.** The pack's payment modes are pinned to `portfolio`'s `PaymentMode` by
  `AgreementDateValueTest.java:249`. A term that is neither `SHORT_TERM` nor `LONG_TERM`
  (`DeclaredCapitalGainsParts.java:58` – `:68`) and a charge-back event with no period
  (`ReinvestmentChargeBack.java:144` – `:146`) are refused by name.
- **Order does not change a figure.** Each advance-tax instalment and each deferment step is worked out on its own
  (`AdvanceTaxNode.java:85` – `:94`, `InterestAndFeeNode.java:213`), so a pack listing them out of order moves
  only the trace's order.
- **Reasons.** All 185 `ReasonCodes` constants have a `FACTS` entry and a caller in `src/main`; a `Reason` with
  the wrong facts is refused (`Reason.java:20` – `:26`).
- **Catalogue placeholders** share `RuleId`'s grammar (`ClaimCatalogue.java:42`, `RuleId.java:23`). A claim's
  placeholder must name an amount every version defines (`ClaimCatalogue.java:214`, `:227` – `:236`).
- **No law in Java** in these packages: every limit, date and rate is a field the row supplies.

### C-4 · S4 · classes 7 and 9 (nothing silent) — three conditions read sets no rule's context fills → W-489

- **Where:**
  - `ConditionContext.java:17` promises that every lookup for a fact the context does not hold throws.
  - `ComponentPresent`, `EvidenceRecorded` and `HasIncomeUnderHead` read a set instead
    (`ComponentPresent.java:24`, `EvidenceRecorded.java:24`, `HasIncomeUnderHead.java:26`), and an empty set
    answers false.
  - No production context ever fills `componentsPresent` or `evidenceRecorded`. A rule's context
    (`NodeContext.java:371`, through `ConditionContext.java:99`) and `MedicalTreatmentAbroadNode.java:125` pass
    empty sets. Only a form's or an election's context fills `headsWithIncome` (`TaxCalculator.java:121`, `:187`).
  - `ConditionJson.java:159` – `:164` loads all three in any row. No shipped pack uses `ComponentPresent` or
    `EvidenceRecorded`; `HasIncomeUnderHead` appears only in elections and forms.
- **Input → wrong output:** a law row with `{"type": "ComponentPresent", "code": …}` loads and passes its checks.
  It is then false for every taxpayer, so the deduction is refused with "… is present" as the reason, not a pack
  error. The same holds for `EvidenceRecorded`, and for `HasIncomeUnderHead` in a law row.
- **Fix:** feed the two sets or remove the two predicates and `EvidenceType`; refuse `HasIncomeUnderHead` where
  the context holds no return.

### C-5 · S4 · class 9 (no dead weight) — pack data loaded, checked and never read → W-489

- `ComponentLifecycle.supersededBy` and `onWithdrawal` (`ComponentLifecycle.java:17` – `:18`, loaded at
  `RegistryJson.java:135` – `:137`):
  - no code in `src/main` or `src/test` calls either accessor;
  - `DeprecationPolicy`'s three variants describe what a draft does on reload (`DeprecationPolicy.java:7` –
    `:10`), and nothing does it.
- `ComponentDefinition.treatment` (`:58`, loaded at `RegistryJson.java:68`) is read only by
  `LiquidityCoverageTest`, though the class says each attribute is "read rather than branched on" (`:25`).
  `isCash()` (`:124`) is called only by a test.
- `GoverningInstruments.anyUnverified()` (`:32`) has no caller.
- `TaxYearRegistry`, `TaxYearRegistryEntry` and `UnsupportedTaxYearException` are reached only from tests. A year
  with no pack is `TaxLaw`'s `IllegalArgumentException` (CLAUDE.md).
- **Input → wrong output:** a pack's `AutoMigrate` to a successor code loads and is checked against
  `supersededBy` (`ComponentLifecycle.java:31` – `:36`). A draft naming the withdrawn code is still not migrated.
- **Fix:** remove what has no caller, or give it the caller its Javadoc describes; each removal is its own approved
  step.

### C-6 · S4 · classes 1 and 3 — a section's placeholder reaches a claim unfilled, and its field is not checked → W-489

- **Where:**
  - `RulePackCompiler.java:144` – `:146` copies the section's `plainName` and `summary` into a compiled claim,
    but takes its figures only from the claim's own texts (`ClaimCatalogue.placeholdersOf`).
  - `ClaimPlaybook.java:81` passes both through unfilled.
  - `SectionCatalogue.checkText` (`:142` – `:146`) checks a placeholder's rule but not its field.
    `SEC-ROUNDING-OFF-AMOUNT-PAYABLE.json:16` names `{{RATE-ROUND-PAYABLE.toNearest}}`, a field under the row's
    `rounding` (`RATE-ROUND-PAYABLE.json:27`), not its `definition`, which `ClaimCatalogue.java:230` reads.
- **Input → wrong output:** a claim naming that section answers `summary` with the literal
  `{{RATE-ROUND-PAYABLE.toNearest}}`. Today no claim names either rounding section, so no user sees it.
- **Fix:** fill a section's placeholders with the claim's, under the claim's field check.

### C-7 · S4 · class 9 → W-489

- Fully qualified names written inline, as C-3: `java.util.Optional` in `AllOf.java:45` and
  `ConditionContext.java:156` – `:157` (which imports `Optional` at `:7`); `java.time.LocalDate` in
  `ComponentLifecycle.java:41`.
- `AllOf.firstFailing` (`:44` – `:45`) has no caller in `src/main`, and its Javadoc says it answers "the whole
  conjunction where none does"; it answers empty.

### Noted, not placed (S2)

- For W-351e (class 8): `ConditionTest` proves `ComponentPresent` and `EvidenceRecorded` with contexts no
  production path builds (C-4).

## Slice S3 — loading the packs (read 2026-12-05)

**Read whole:** `rules/pack` (22 files); `rules/timeline` (`TimelineReader`, `Timeline`, `RulePackCompiler`,
`ClasspathRulePackProvider`, `ShippedRulePacks`, `RulePackLock`, `CompiledPack`, `SetVersions`,
`RegimeElections`); `rules/json` (`PackJson`, `ValueJson`, `RuleJson`, `ShapeJson`, `RegimeJson`,
`RegistryJson`, `LiquidityJson`, `RuleSetJson`, `JsonPackAssembler`). **Read for their defaults and unchecked
reads:** `ConditionJson`, `DefinitionJson`, `ItrFormJson`, `CertificateJson`, `ExplanationJson`. **By header and
test:** `rules/generated` (534 constants, pinned to the packs by `GeneratedConstantsTest`); `PackDiff`, `PackLint`
and `PackReview`, the build-time review of D-452, called from tests by design.

**Checked and holding:**
- **One version a day.** Overlapping versions are refused when the timeline is read: rules
  (`TimelineReader.java:330` – `:345`), sets and certificates (`SetVersions.java:64` – `:74`), elections
  (`RegimeElections.java:60` – `:70`). So `RuleRow.versionAt`'s first match (`RuleRow.java:102` – `:107`) is the
  only match. A `PendingNotification` holds no day (`Validity.java:116` – `:124`).
- **Mid-year changes** are taken in date order (`TemporallyApportionedCap.java:101`), and an undetermined combination
  is refused, never guessed (`:55`, `:73`).
- **Order is fixed.** The compiled pack is sorted by id (`RulePackCompiler.java:581` – `:583`); a rule set's members are
  ordered by position or by id (`RuleSetJson.java:90`, `:98`); a duplicate rule, regime, component, fund, declaration
  or set is refused.
- **The lock** compares every rule's checksum and every layer's both ways (`RulePackLock.java:97` – `:124`).
- **A regime's timeline entry** keeps its last election (`TimelineReader.java:207` – `:210`), but only its code,
  lifecycle and provisions are read from it (`RulePackCompiler.java:371`, `:392`, `CoverageRegister.java:125` –
  `:128`). The year's election is chosen by date (`RegimeElections.java:29` – `:43`).
- **Every key in the shipped JSON is read.** Of 719 key names, those no loader names are map keys, the acts' section
  index and the locks' notes.

### C-8 · S4 · classes 5 and 6 (a date's edge) — a component or fund valid for part of a year is dropped for all of it → W-489

- **Where:**
  - A component is kept in a year's pack only if it is valid the whole year: `RulePackCompiler.java:452` →
    `ComponentLifecycle.java:47` – `:48` → `DateRange.coversTaxYear` (`DateRange.java:44` – `:45`).
  - A fund is the same (`RulePackCompiler.java:464`).
  - A rule version (`:566`) and a declaration (`:479`) are kept where they overlap the year.
- **Input → wrong output:** a component whose lifecycle runs from 2026-10-01 is missing from the 2026-27 pack. A draft
  entering it for that year is refused by `ComponentPartitionNode.java:73` – `:76` with `IllegalStateException`, a
  500, though pay from October is pay of the year. A component withdrawn on 2026-09-30 is refused for April to
  September too.
- **Today:** every shipped component and fund runs from 1 April, with no mid-year end.
- **Fix:** decide whether a part-year component is kept, as a rule version is, or refused at load.

### C-9 · S4 · classes 1 and 9 (nothing silent) — a misspelt field in a pack loads silently → W-489

- **Where:**
  - `PackJson` reads each field by name (`PackJson.java:273` – `:282`), and no loader refuses a field it does not
    know. Only `CertificateJson.requireOnly` does (`:172` – `:175`).
  - An optional field that is misspelt therefore reads as absent, and takes its default.
- **Input → wrong output:** `OS-LIFE-POLICY-PREMIUM.json:77` states `"ifscIssuedFrom": "2025-04-01"`, read at
  `DefinitionJson.java:161`. Written as `"ifscIssuedFrom "` or `"ifscIssuedOn"`, the row loads with no date, so
  `PolicyPremiumLimits.limitFor` (`:37`) treats an IFSC office's policy as free of the premium limit whenever it was
  issued. A policy issued before 2025-04-01 is then exempt in full where the row limits it.
  - The same holds for `ItrFormJson`'s `sign` (`:66` – `:67`) and `noneApplied` (`:92`) defaults.
- **Today:** no shipped key is misspelt (above). `PackReview` shows an added key to the reviewer, but nothing refuses
  it.
- **Fix:** refuse an unknown key in every loader, as `CertificateJson` does; a key starting with `_` stays a note.

### C-10 · S4 · class 9 → W-489

- Fully qualified names written inline, as C-3:
  - `java.util.Locale` in `RulePackRef.java:36`, `:60`;
  - `java.util.Comparator` in `RulePack.java:235`;
  - `java.util.function.Supplier` and `java.util.Arrays` in `PackJson.java:53`, `:254`, `:270`;
  - `…cap.CapShape` and `…condition.Condition` in `RuleJson.java:119`, `:122`;
  - `java.util.LinkedHashSet` in `ShapeJson.java:90`, `:149`;
  - `java.util.function.Function` and `java.util.Arrays` in `RegimeJson.java:96`, `:103`.
- `RuleJson.java:58` – `:60` passes `null` into `RuleRow` for "no combination rule", where the standard asks for
  `Optional` at a boundary.
- `JsonPackAssembler.java:89` – `:90` drops the parse exception's cause; the other loaders keep it.

### Noted, not placed (S3)

None.

## Slice S4 — checking and filing (`rules/validate`, `coverage`, `filing`)

**Read whole:**
- `validate`: `PackValidator`, `LiquidityCoverage`, `ItrFormReferences`, `ItrFormCoverage`, `EmployerFundReferences`,
  `DeclarationReferences`, `ReturnFactReferences`, `ItrScheduleReferences`, `CapitalGainsPartReferences`,
  `PackValidationException`.
- `coverage`: `Coverage`, `SectionRef`, `CoverageRegister`.
- `filing`: all 29 files. `FieldSource` was read through its records and their checks.

**Checked and holding:**
- **`PackValidator` runs at start-up**, not only in the build: `TaxEngineConfig` → `ShippedRulePacks.compile` →
  `PackValidator.validate` (`ShippedRulePacks.java:50`). A pack that fails a check stops the boot.
- **The reference checks walk every condition shape.** `AllOf`, `AnyOf` and `Not` are recursed in
  `EmployerFundReferences.java:57` – `:65`, `DeclarationReferences.java:74` – `:83`, `ReturnFactReferences.java:50` – `:66`
  and `CapitalGainsPartReferences.java:128` – `:136`. A form's conditions, bars and furnishing are all read
  (`DeclarationReferences.java:65` – `:71`).
- **Form selection fails closed.** An unanswered question makes a form `UNDETERMINED`, and the cascade stops there
  rather than skipping to a later form (`ItrFormSelector.java:58` – `:77`, `:87` – `:98`; `FormVerdict.java:50` – `:61`).
  I19 and I20 (`ItrFormCoverage.java:40` – `:66`) keep a person type and return kind from having no form or two.
- **A form cell that cannot be read says why.** `FilledCell` carries a figure or a reason, never both and never
  neither (`FilledCell.java:28` – `:31`). `SumOf` passes on the reason of the term it lacks
  (`ScheduleMapper.java:352` – `:355`). I21 refuses a sum naming an unplaced cell (`ItrScheduleReferences.java:61` – `:63`).
- **An accrual by period** refuses an undated item, an item dated outside the year, and gains with a loss set off
  against them (`ScheduleMapper.java:227` – `:247`), rather than placing them in a period by guess.
- **The coverage register** is checked both ways against the Acts' section lists (`CoverageRegister.java:145` – `:159`).
  Its callers are the compiler (`RulePackCompiler.java:133`) and the coverage tests.
- **Certificates** check that every sum, agreement and comparison names a cell the certificate prints
  (`CertificateSpec.java:55` – `:60`, `:99` – `:109`, `:122` – `:135`).

### C-11 · S4 · classes 8 and 5 (a date's edge) — I13 checks only the year's first and last day → W-489

- **Where:**
  - `checkYearIsCoveredWithoutGapOrOverlap` promises "no gap and no overlap" (`PackValidator.java:333`). It tests only
    the year's start and end (`:360` – `:371`).
  - Its overlap half (`covering > 1`, `:366`) cannot fire for a loaded pack, because `TimelineReader.java:330` – `:345`
    already refuses overlapping windows.
- **Input → wrong output:** take a `TAX_YEAR` rule with two versions, 1 Apr – 30 Sep and 1 Nov – 31 Mar, each capping at
  ₹1,50,000, combined `PRORATE_PER_SEGMENT` on `Days`. Both ends are covered, so I13 passes.
  - `TemporallyApportionedCap.segments` (`:94` – `:103`) clips only the versions in force, so October is in no segment.
  - `prorated` (`:82` – `:85`) then sums ₹1,50,000 × 183/365 + ₹1,50,000 × 151/365 = ₹1,50,000 × 334/365 = **₹1,37,260.27**.
    By hand, Apr – Sep is 30+31+30+31+31+30 = 183 days and Nov – Mar is 30+31+31+28+31 = 151 days.
  - The person loses ₹12,739.73 of cap for a month the law did not leave empty.
  - A rule that is not apportioned is read only on the year's last day (`TemporalContext.java:62` – `:63`,
    `RuleRow.java:102` – `:107`), so its gap is never seen at all.
- **Today:** no shipped rule has a mid-year gap. The figure needs a pack-editing error.
- **Fix:** walk the year's covered days end to end, as `LiquidityCoverage` does with `firstUnaccountedDay`
  (`LiquidityCoverage.java:37` – `:40`). Drop the overlap branch, or keep it with a test that builds an overlapping
  pack by hand.

### C-12 · S4 · classes 8 and 9 (no dead weight) — three checks that cannot fail for a loaded pack → W-489

- **Where:**
  - `checkEveryVersionHasAnAmendment` (`PackValidator.java:432` – `:443`) tests `introducedBy() == null`.
    `RuleJson.java:104` always builds it through `ValueJson.amendment` (`:47` – `:52`), whose fields are required.
    Only `RuleVersion`'s own constructor (`:55`) could refuse it, and it does not.
  - `checkVerificationFollowsPublication` (`:454`) guards `instrument != null` and `accessedOn() != null`. Both are
    required at load (`ValueJson.java:29`).
  - I9, `checkBehavioursResolveBothWays` (`:308` – `:330`), always runs against `RegimeBehaviourRegistry.empty()`
    (`:70` – `:71`), the only form the app calls. As a result:
    - a regime naming a `behaviour` stops the boot, since nothing is ever registered;
    - the "registered but unreferenced" half (`:323` – `:329`) can never fire;
    - `RegimeSpec.behaviour()` is read only here (`:313`).
    - No shipped regime states `"behaviour"`. `DataDrivenRegimeBehaviour` is reached from `RegimeBehaviourRegistry`
      and its test, never from a computation.
- **Input → wrong output:** none today. Each check reads as a guarantee it does not give. The `behaviour` field is
  loaded data that no year can use.
- **Fix:** make the null guards non-null checks in `RuleVersion`, or delete them. Either register behaviours where the
  app validates or remove `behaviour` and the registry, after deciding which (C-5's shape).

### C-13 · S4 · classes 2 and 9 (nothing silent) — a form cell keyed by a free string reads ₹0 when the string matches nothing → W-489

- **Where:**
  - A cell reads set-off rows and columns, other-source kinds, special-rate codes and item figures by string.
  - `ItrScheduleReferences.java:64` – `:76` leaves these to "the persona tests".
  - A row that is not in the run's set-off is skipped (`ScheduleMapper.java:271` – `:273`), an unknown kind reads ₹0
    (`:190` – `:192`), and so does an unknown special rate (`:315`). A missing column or node is `unavailable`
    instead (`:275` – `:277`, `:301` – `:303`).
- **Input → wrong output:** in a form JSON, take a `FromSetOff` cell with `"rows": ["SALARIES", "HOUSE_PROPERTY"]`.
  If `"HOUSE_PROPERTY"` is written `"HOUSE_PROPERTIES"`, the cell prints only salaries' figure as the total, with no
  reason.
  - No test names the set-off vocabulary: a grep of `src/test` for `CURRENT_YEAR_LOSS_LEFT` and
    `otherSourcesLossSetOff` finds nothing.
- **Today:** 37 of the shipped forms' 41 row, column and kind strings appear in `taxengine`'s `api`, `node`, `input`
  or `result` code. The other four are capital-gains parts the pack declares (`LONG_TERM_LISTED_EQUITY` in
  `CG-PART-LONG-LISTED.json`, and so on), and nothing checks a `FromSetOff` row against them. No form uses
  `SPECIAL_RATE`.
- **Fix:** make the vocabularies data the pack declares (or enums the engine owns) and check every cell against them at
  load. Read a set-off row the run lacks as `unavailable` unless the cell says `NIL`, as `FromRules` does
  (`FieldSource.java:60` – `:67`).
- **Also:** `ItrFormSelector.mannersOpen` (`:100` – `:105`) evaluates furnishing conditions without the
  unanswered-question check used for conditions and bars (`:58` – `:77`). A furnishing condition reading a declaration
  would throw `IllegalArgumentException` (`Declarations.java:46` – `:53`), a 400, rather than leaving the form's manner
  undetermined. The only shipped furnishing condition is ITR-1's `PAPER` `AgeAtLeast 80`, which reads none.

### C-14 · S4 · class 9 → W-489

- Fully qualified names written inline, as C-3 and C-10:
  - `…pack.RuleRow` in `PackValidator.java:167`, `:279`, `:346`, `:402` – `:403`, `:433`, `:450` and
    `CapitalGainsPartReferences.java:47`;
  - `…cap.AggregateWithCeiling` in `PackValidator.java:282`;
  - `java.util.Comparator` in `CertificateSpec.java:69`.
- `ItrScheduleReferences.java:100` – `:110` reads `declarations().get` and tests it for `null`, where
  `DeclarationReferences.java:54` wraps the same lookup in `Optional`.

### Noted, not placed (S4)

None.

## Slice S5 — the nodes, first half (`node`, files A – L)

**Read whole:** all 52 files of `node` whose names start A to L, 7,690 lines.

**Checked and holding:**
- **Every capital-gains part is fed into the set-off.** `CapitalGainsNode.evaluate` walks only the absorption order
  (`CapitalGainsNode.java:145` – `:163`), but a bucket's part comes from a `BucketPart` row
  (`:301` – `:310`). `CapitalGainsPartReferences` (S4) makes the order name every declared part and refuses a
  `BucketPart` naming an undeclared one, so no part's net is skipped.
- **Interest cannot go negative when more was paid than was due.** `InterestCalculation.base` floors the base at
  nil before rounding (`InterestCalculation.java:22` – `:23`). An over-paid shortfall (`InterestAndFeeNode.java:181` –
  `:188`) or deferment step (`:223` – `:224`) therefore adds nothing rather than subtracting.
- **Own-residence interest is capped across houses together.** `HousePropertyInterest.ownResidenceAllowed`
  (`:156` – `:171`) gathers every own residence's interest before applying the two limits and their aggregate.
- **What cannot be split is refused, not guessed.** Examples: donations over the qualifying limit at two shares
  (`DonationDeduction.java:183` – `:191`), a premium covering a senior and a non-senior (`HealthInsuranceDeduction.java:250` –
  `:253`), two disabled dependants (`DisabilityDeduction.java:121` – `:124`), s.133 with s.134 (`ChapterEightNode.java:124` – `:128`).
- **An entered fact no row reads is refused.** Examples: `AccommodationFacts.java:61` – `:69`, `EntryFacts.java:60` – `:69`,
  pre-construction interest with no row (`HousePropertyInterest.java:268` – `:273`), and a component not in the year's
  registry (`ComponentPartitionNode.java:70` – `:79`; C-8 is the part-year case).
- **A previous owner's cost not entered** is computed at nil, with a notice saying so (`CapitalGainsPreviousOwner.java:73` –
  `:90`). Nil cost can only raise the gain.

### C-15 · S2 · classes 7 and 6 — overlapping tenancies each exempt the whole house rent allowance for their days → W-490

- **Where:**
  - `ExemptionNode.houseRentAllowance` (`:142` – `:170`) makes one line per tenancy. Each line apportions the year's
    allowance received to that tenancy's days (`:179`) and caps the exemption at it (`:186` – `:188`).
  - The lines are then summed (`:107`).
  - A tenancy is checked only against the tax year (`requireWithinYear`, `:194` – `:199`), never against the other
    tenancies. Nothing in `Tenancy` (`input/Tenancy.java:23` – `:33`) or `taxplanning` refuses an overlap.
- **Input → wrong output:** take one employment with house rent allowance received of ₹1,20,000 for the year. Two
  tenancies are entered, each occupied 1 Apr – 31 Mar and each paying enough rent that the allowance limb is the least.
  - Each tenancy's apportioned allowance is ₹1,20,000 (365 of 365 days), so each line exempts ₹1,20,000.
  - The exemption is ₹2,40,000, which is ₹1,20,000 more than was received.
  - Gross salary is therefore understated by ₹1,20,000, and tax with it.
  - `ExemptionNodeTest` has no overlapping case. Its two-tenancy test (`:272`) checks only the landlord-particulars
    notice.
- **Fix:** refuse tenancies whose periods overlap, or apportion the allowance once over the days covered. A failing test
  first.

### C-16 · S2 · class 7 (an aggregate not fed) — the house-loan and electric-vehicle-loan limits are applied per loan → W-491

- **Where:**
  - `LoanInterestDeduction.lines` makes one line per loan (`:60` – `:62`), and each line is `Money.min(interest,
    limit.limit())` (`:127`). No total is kept across the loans of one row.
  - The row's own text puts the limit on the assessee's deduction. `DED-HOUSE-LOAN.json`'s `_note` quotes s.131(1):
    "shall be allowed a deduction of interest payable on loan … subject to a maximum limit of ₹150000".
  - `DED-ELECTRIC-VEHICLE-LOAN.json`'s `_note` quotes s.132(3): "shall not exceed ₹ 150000".
  - The house-property side does aggregate (`HousePropertyInterest.java:156` – `:171`).
- **Input → wrong output:** take two house loans, each sanctioned 10 May 2021 with a stamp-duty value of ₹40 lakh,
  each with ₹2,00,000 of interest payable. This is the qualifying case of `LoanInterestDeductionTest.java:99`, entered
  twice.
  - Each line allows ₹1,50,000, so ₹3,00,000 is deducted.
  - Read as the quoted text reads, the limit is ₹1,50,000.
  - Every test enters a single loan per run (`LoanInterestDeductionTest.java:86` – `:224`).
- **Fix:** cap each row's loans together, as `ownResidenceAllowed` does. A failing test first. Whether s.131 and s.130
  (the earlier row) share one limit is read from the sections in the fix item, not assumed here.

### C-17 · S4 · classes 9 (facts not rules) and 6 — trace text states a rate the pack holds → W-489

- **Where:**
  - `DonationDeduction.java:119` writes "10% of adjusted gross total income". The limit beside it is computed from
    `DED-DONATION-QUALIFYING` (`:112`), whose `percent` is `"10"`.
  - `AssetPerquisite.java:81` writes "ten per cent a year of the cost". The value is computed from `PERQ-ASSET-USE`
    (`:74` – `:76`), whose `percent` is `"10"`.
  - `CapitalGainsNode.java:179` – `:180` writes "the 20 per cent measure" for a nil indexed measure.
- **Input → wrong output:** none today: the texts match the rows. A rate change in the pack would change the figure
  but leave the trace naming the old rate. The 2026-10-21 audit blanked strings before searching (its line 48), so none
  of these is a row there.
- **Fix:** take the rate into the text from the row (or the `CapResult`), as `AdvanceTaxNode` and `GiftPerquisite` do
  with their limits.

### C-18 · S4 · classes 6 and 9 → W-489

- `CapitalGainsCostOfAcquisition.Taken.isFairMarketValue` (`:52`) is set true for any cost the law puts in place of the
  price. That covers a liquidation value (`:135`), a cost taxed on receipt (`:138`, which is the price paid plus the
  amount taxed, `CapitalGainsTaxedOnReceipt.java:40` – `:41`) and a previous owner's value (`:141`).
  - `CapitalGainsCharges.gainOf` then drops the bucket's acquisition charges and says they were "replaced by the fair
    market value taken as the cost" (`CapitalGainsCharges.java:57`, `:61`). For a cost taxed on receipt this text is
    wrong.
  - Whether such charges belong in that cost is for the fix item to read from the section, not assumed here.
- `java.util.IdentityHashMap` is written inline at `CapitalGainsNode.java:122`, as C-3.

### Noted, not placed (S5)

None.

## Slice S6 — the nodes, second half (`node`, files M – Z)

**Read whole:** all 33 files of `node` whose names start M to Z, 4,902 lines.

**Checked and holding:**
- **A house-property loss over the row's limit is carried forward, not lost.** `SetOffNode.setOff` sets off the capped
  amount and returns the whole remainder for carrying forward (`SetOffNode.java:190` – `:206`). A loss the regime
  forbids gets a nil line naming the reason, not silence (`:181` – `:188`). An elected order must name the declared
  heads (`:359` – `:364`).
- **Rebates cannot exceed the tax they reduce.** Overlapping rebate rows are refused (`RebateNode.java:102` – `:106`,
  `:125` – `:128`). A marginal relief larger than the surcharge is refused (`SurchargeNode.java:145` – `:148`), and so is
  a ceiling limited in a way no source gives (`:326` – `:333`).
- **One limit is shared across this year's payments.** Voluntary-retirement payments share one limit
  (`RetirementNode.java:242` – `:251`). Notified limits share one limit, after earlier years' use
  (`NotifiedRetirementLimits.java:105` – `:131`).
- **The accommodation salary never subtracts another employer's exemptions.** `PerquisiteNode.salaryFor` takes the
  year's exemptions from one employment's base (`PerquisiteNode.java:240` – `:243`). That is safe because
  `ExemptionNode` refuses any exemption claimed with more than one employment (`ExemptionNode.java:94` – `:101`).
- **What cannot be split is refused.** Examples:
  - an entertainment allowance from two Government employments (`SalaryDeductionNode.java:148` – `:152`);
  - employer pension contributions from two employments (`PensionDeduction.java:102` – `:106`);
  - two reinvestments naming one transfer (`ReinvestmentExemption.java:131` – `:134`).
- **A fact the row does not read is refused.**
  - `VehicleFacts.java:52` – `:64` and `ReadFacts.java:39` – `:55` refuse such facts.
  - A merchant banker's specified date is refused if it is more than the row's window before exercise
    (`SpecifiedSecurityPerquisite.java:87` – `:96`) or if it is after exercise (`EmployerShareAllotment.java:48`).

### C-19 · S2 · classes 1 and 7 — the s.134 rent-paid deduction counts rent from tenancies outside the tax year → W-492

- **Where:**
  - `RentPaidDeduction.line` adds up `rentPaid` over every tenancy the assessee does not own
    (`RentPaidDeduction.java:62`, `:144` – `:146`). It applies no window.
  - `requireMonthsOccupied` skips a tenancy outside the year when it counts months (`:118` – `:121`), but the rent of
    that tenancy is still in the sum.
  - A tenancy's rent is the rent "paid for" its period (`Tenancy.java`, its compact constructor message). The house rent
    allowance path therefore refuses a tenancy that runs outside the year, "Rent is entered for the window occupied"
    (`ExemptionNode.java:194` – `:199`). Employer accommodation does the same (`PerquisiteNode.java:246` – `:251`).
    The rent-paid deduction has no such guard.
  - Nothing refuses such a tenancy on the way in. `liesWithin` and `overlapsTaxYear` appear in `src/main` only in
    the engine sites named here and in `RentRoomPricing:226`.
  - The tests enter only in-year tenancies (`RentPaidDeductionTest.java:53`, `:149`, `:222`, `:241`).
- **Input → wrong output:** TY 2026-27, total income before the deduction ₹5,00,000, 12 months of stay declared.
  - Tenancy A runs 1 Apr 2026 – 31 Mar 2027 at ₹60,000.
  - The least of the three `DED-RENT-PAID` limbs (rent less 10% of total income; ₹5,000 a month; 25% of total income)
    is the least of ₹10,000, ₹60,000 and ₹1,25,000, which is **₹10,000**.
  - Now also enter last year's tenancy B, 1 Apr 2025 – 31 Mar 2026 at ₹60,000. Rent becomes ₹1,20,000, so the least of
    ₹70,000, ₹60,000 and ₹1,25,000 is **₹60,000**. That is ₹50,000 deducted too much.
  - A tenancy that straddles the year's start or end adds all of its rent in the same way.
- **Fix:** refuse a tenancy that runs outside the year, as `ExemptionNode.requireWithinYear` does, or count only the
  in-year part. A failing test first.

### C-20 · S4 · class 9 (facts not rules) — who may shift the basic-exemption shortfall is decided in Java → W-489

- **Where:** `TaxByBasisNode.shiftShortfall` shifts the unused basic exemption onto special-rate gains only for "a
  resident individual or HUF". It decides this with `residence() != NON_RESIDENT` and `instanceof Individual` /
  `instanceof Huf` (`TaxByBasisNode.java:221` – `:223`).
  - The row `RATE-CG-SHORTFALL-ORDER` has `conditions: []` in both versions. Its `_note` quotes the class from
    s.196(2), s.197(2) and s.198(3).
  - The vocabulary already has `IsResident` and `HasPersonType` (`rules/condition`).
  - The 2026-10-21 audit has no row for it: neither `TaxByBasis` nor "shortfall" appears there.
- **Input → wrong output:** none today. A year that widens or narrows the class would need a code change.
- **Fix:** put the class on the row as conditions and evaluate them. Run the existing shortfall tests unchanged.

### C-21 · S4 · classes 9 and 6 — trace text states the furniture rate → W-489

- `PerquisiteNode.furniture` writes "ten per cent a year of the cost" (`PerquisiteNode.java:224`). The value is
  computed from `PERQ-ACCOM-FURNITURE`, whose `percent` is `"10"`. This is C-17's class.
- The audit's `PerquisiteNode` rows are `:158` – `:159` (the continued cap), not this line.

### C-22 · S4 · class 9 — a payment dropped without a line; one lookup with two null treatments → W-489

- **A dropped payment:** `RetirementNode.payment` returns no line for a payment whose row does not apply in the regime
  (`RetirementNode.java:157` – `:158`). `SalaryDeductionNode.java:119` – `:124` and `SetOffNode.java:181` – `:188`
  write a nil line with the verdict instead. This is latent: all 19 `RET-*` rows are `AllRegimes`.
- **One lookup, two treatments:**
  - `pack().components().get(code)` is tested for `null` in some places: `RetirementNode.java:139`, `:181`,
    `NotifiedRetirementLimits.java:192` and `SalaryDeductionNode.java:179`.
  - The same lookup is dereferenced directly in others: `SalaryBaseNode.java:111` and `ScheduleXvDeduction.java:137`.
  - This is C-14's class.

### Noted, not placed (S6)

- These are already rows in the 2026-10-21 audit, so they are not placed again:
  - `MealPerquisite`, `MotorCarPerquisite` (`:65`, `:70` – `:74`, `:150` – `:151`) and `NotifiedRetirementLimits`;
  - `RetirementNode` (`:153`, `:208`, `:240`), `SalaryDeductionNode:177` and `ScheduleXvDeduction:123` – `:134`;
  - `SpecifiedSecurityPerquisite` (fair market value by basis), `SurchargeNode` and `OtherSourcesNode` (kind → treatment).
- The audit's line numbers predate later edits. The row is what places them.

## Slice S7 — the pipeline and the API (`pipeline`, `api`, `result`, `trace`, `config`)

**Read whole:** all 63 files of the five packages, 5,212 lines.

**Checked and holding:**
- **A node reads only what it declared.** A slot outside `requires()` is refused (`NodeContext.java:218` – `:226`). So is a rule
  outside `ruleSets()` (`:286` – `:297`), and a set read with another selection than the pack gives it (`:300` – `:311`).
  A slot is written once (`:150` – `:154`).
- **A failing node stops the run.** No `catch` appears in the loop (`PipelineRunner.java:122` – `:130`).
- **The order is fixed.** Ties go by listed order (`TopologicalSort.java:75` – `:78`, `:112`). A cycle or a slot no
  node produces is refused (`:61` – `:68`, `:80` – `:82`). Two writers of one slot are refused (`NodeRegistry.java:52` – `:60`).
- **A computation is projected only from its own run.** The inputs fingerprint must match (`ComputationProjector.java:39` –
  `:42`).
- **A form cell that adds up a rule's lines without naming a kind gets only that rule's deduction.**
  - `ScheduleMapper.fromRules` adds up every money line of each named rule (`ScheduleMapper.java:321` – `:335`, fed by
    `ReturnFigures.java:125` – `:130`).
  - The measure lines found in the deduction nodes sit on rules of their own, which no such cell names:
    `RS_DED_HEALTH_CHECKUP` (`HealthInsuranceDeduction.java:293` – `:295`) and `RS_DED_DONATION_QUALIFYING`
    (`DonationDeduction.java:117`).

### C-23 · S3 · classes 1 and 6 — pricing the claims fails for anyone whose employer pays into NPS → W-493

- **Where:**
  - `ClaimPricing.price` runs the computation again with each claim's rules withheld (`ClaimPricing.java:48` – `:51`).
  - `NodeContext.chosen` treats a withheld row in two ways:
    - In a rule set of one row selected by regime, the row is kept (`NodeContext.java:326` – `:327`), so the node sees the
      `Withheld` verdict and writes a nil line.
    - In a larger set, `appliesHere` drops the row (`:342` – `:346`, via `inRegime` `:400` – `:402`).
  - The employer-NPS claim leads `DED-NPS-EMPLOYER-OTHER` and covers `DED-NPS-EMPLOYER-GOVT` and
    `DED-NPS-EMPLOYER-NEW-TAX-REGIME`, all three rows of `RS-DED-NPS-EMPLOYER`. That set takes `EXACTLY_ONE`.
  - `PensionDeduction.employerContributions` still keeps the contribution, because `RowReach` reads only item
    conditions (`PensionDeduction.java:138` – `:146`).
  - `employerRow` then asks for exactly one row and finds none (`:131`).
  - The catalogue's only other claim set with several rows, `RS-REL-ARREARS-RECEIPT`, takes `AT_MOST_ONE`. Dropping its
    row there gives the intended run without the claim.
- **Input → wrong output:** `Fixtures.salaried("1600000", "800000", …)`, TY 2026-27, the new regime, an employer
  contribution of ₹1,00,000 to `NOTIFIED_PENSION_SCHEME`. `TaxOptimiser.priceClaims` throws:
  `IllegalStateException: Rule set RS-DED-NPS-EMPLOYER has 0 of its rows [DED-NPS-EMPLOYER-GOVT,
  DED-NPS-EMPLOYER-NEW-TAX-REGIME, DED-NPS-EMPLOYER-OTHER] applying in regime NEW_TAX_REGIME for 2026-27 …; exactly one
  must`, at `PensionDeduction.employerRow(PensionDeduction.java:131)`.
  - This was a throwaway probe test, run once and deleted. No source changed.
  - Two routes reach it: `GET …/drafts/{draftId}/claims` and `…/drafts/{draftId}/document-checklist`
    (`DraftComputationController.java:144` – `:156`, through `DraftClaimsService.java:68` and
    `DraftDocumentChecklistService.java:75`). Both answer 500 for every such draft.
  - No test prices claims with an employer contribution: `ClaimPricingTest`, `ClaimFinalAmountTest` and
    `DraftClaimsServiceTest` enter none.
- **Fix:** treat a withheld row the same way in every set. Keep it chosen and let the node read the `Withheld` verdict,
  as single-row sets do, or let the employer path read "none applies" as nil. Use the probe's case as the failing test
  first.

### C-24 · S4 · class 9 — `null` across the API boundary → W-489

- `ComputedTax.Bucket` carries `term`, `termRow`, `monthsRead` and `leftOutBy` as nullable fields
  (`ComputedTax.java:118` – `:119`). `TaxCalculator.buckets` fills them with `.orElse(null)` (`TaxCalculator.java:244` –
  `:246`).
- `ComputedTax.Workings` turns a `null` notices list into an empty one (`ComputedTax.java:88`).
- `RunRecomputation.recomputeOn` returns `null` when the target is not in the pipeline (`PipelineRunner.java:212` –
  `:220`). Its one caller (`DefermentRelief.java:81`) asks for `TAX_NETPAYABLE`, which every pipeline holds, so this
  is latent.

### C-25 · S4 · class 6 — law read outside a run takes the 1 April version → W-489

- `TaxLaw.versionsInForce` keeps the versions whose validity contains the year's first day (`TaxLaw.java:203` – `:206`).
  The callers are the standard-deduction ceiling, the cess, the particulars that may lower a salary deduction, the
  evidenced claims and the start-up deferral (`:148` – `:201`).
- A run takes `TemporallyApportionedCap.governingVersion` instead, so a version starting mid-year is read by the
  computation but not by these. This is C-8's class.
- `salaryCertificateLaw` also leaves out, without saying so, a regime whose standard deduction is not a `LeastOf` with a
  `Fixed` limb (`:152` – `:155`).

### C-26 · S4 · class 9 — inline names; rates in comments → W-489

- Inline names, as C-3: `java.util.Comparator` at `NodeRegistry.java:145`, and the fully qualified
  `com.thiru.wealthlens.taxengine.rules.id.RuleId` at `TaxComputation.java:107`.
- Javadoc states rates the pack holds:
  - "fifteen per cent" for the surcharge limit (`TaxByBasis.java:18`; both `RATE-SUR-*-LIMIT` rows hold `"15"`);
  - "20%, … 12.5%, … 30%" (`SpecialRateId.java:7` – `:8`);
  - "thirty per cent" (`HousePropertyHead.java:28`, `:30`).

### Noted, not placed (S7)

- `TaxByBasis.java:17` names `RATE-SUR-SPLIT-001`. No rule row has that id, but it is the rulebook entry the
  `RATE-SUR-*` rows' `_note` fields cite ("rulebook RATE-SUR-SPLIT-001"), so the name exists.

## Slice S8 — inputs, elections and the optimiser (`input`, `election`, `optimise`)

**Read whole:** every file of `election` and `optimise`. From `input`: `EngineInputs`, `InputsFingerprint`,
`LedgerSnapshot`, `FilingFacts`, `FamilySnapshot` and `Tenancy`. That is 3,242 lines. The other 93 files of
`input`, about 4,240 lines and almost all of them records with constructor checks, were **scanned rather than read
whole**. The scan covered every `throw`, `if`, `null`, `catch`, inline name and rate (S8 triage grep), so a defect
in their record methods could still be unread.

**Checked and holding:**
- **Elections are priced, ties go to the earlier, and declared defaults come first.**
  - `ElectionResolver.java:101` – `:109` (one election) and `:136` – `:145` (jointly) take the least, keeping the earlier
    on a tie.
  - The default regime is sorted first (`RegimeOffers.java:46` – `:47`). The entered own residences are the first house
    candidate (`HouseElection.java:58` – `:60`).
  - A binding election is refused rather than guessed (`RegimeOffers.java:63` – `:67`).
- **The optimiser fails only where it says so.**
  - Only `FundHistoryRequiredException` is caught, and it is recorded as the published `UnpricedNotice`
    (`AllocationPricing.java:311` – `:318`, `:339` – `:346`).
  - The greedy answer is checked by an exhaustive search over the most valuable moves, and a disagreement is
    published (`SalaryOptimiser.java:59`, `:215` – `:217`).
- **The fingerprint does not depend on order.** Maps and sets are sorted, record components go by name, and `null` is
  kept apart from an empty `Optional` (`InputsFingerprint.java:106` – `:146`, `:172` – `:175`). Every component of
  `EngineInputs` is required (`EngineInputs.java:70` – `:89`).
- **Inputs refuse what cannot be.** Examples: negative charges, improvements and payments in capital gains
  (`CapitalGainsInput.java:145` – `:147`, `:255` – `:257`, `:281` – `:283`); negative retirement amounts allowed before
  (`LedgerSnapshot.java:65` – `:70`); a death before birth (`FamilySnapshot.java:72` – `:76`).

### C-27 · S4 · class 1 — a tax payment may be entered negative → W-489

- **Where:** `FilingFacts.Payment` requires a date and an amount but accepts a negative amount (`FilingFacts.java:48` –
  `:60`).
  - The same record refuses a negative `taxAtSource` (`:78` – `:80`), and `CapitalGainsInput.Payment` refuses one not
    above nil (`CapitalGainsInput.java:255` – `:257`).
  - `DraftInputs.Filing` passes the payments in as stored (`DraftInputs.java:152` – `:176`).
- **Input → wrong output:** an advance-tax payment mistyped as −₹10,000 is accepted. `totalAdvanceTaxPaid` and
  `advanceTaxPaidBy` (`:108` – `:123`) then lower the credits, and the interest that reads them is computed on that.
  This is latent: it needs a wrong entry.
- **Fix:** refuse an amount that is not above nil, as `CapitalGainsInput.Payment` does. A failing test first.

### C-28 · S4 · class 9 — inline names, rates in comments, a silent nil → W-489

- Inline `java.util.Comparator` at `InputsFingerprint.java:134` and `:173`, as C-3.
- Javadoc states rates the pack holds, as C-26:
  - `AccommodationProvider.java:12`, `:15` ("ten per cent", "twenty-four per cent");
  - `EmployerAssetUse.java:11`, `Furniture.java:8` ("ten per cent a year");
  - `TransferredAssetKind.java:6`, `:9`, `:12` (50%, 20%, 10%);
  - `Saturation.java:24` ("10 %").
- `OmittedIncomePricing.price` answers ₹0 for a `null` or non-positive amount instead of refusing it
  (`OmittedIncomePricing.java:31` – `:33`).

### Noted, not placed (S8)

- `RentRoomPricing.raised` sets every rented tenancy's rent to the filling rent, including one outside the year
  (`RentRoomPricing.java:215` – `:219`). The s.134 path then prices that tenancy through `RentPaidDeduction`. This is
  C-19's defect reached from the optimiser, and W-492's fix (refuse a tenancy outside the year) covers it, so it is not
  placed again.

## Close

- **The eight slices are read.** The 28 findings are placed:
  - C-15 → W-490, C-16 → W-491, C-19 → W-492, C-23 → W-493;
  - the other 24 (C-1 – C-14, C-17, C-18, C-20 – C-22, C-24 – C-28) → W-489.
- **Phase 1:** W-490, W-491 and W-492 (a wrong figure) and W-493 (two routes answering 500).
- **Phase 4:** W-489 (standards and latent hazards).
- **Left for W-351e (tests):** checks that cannot fail (C-11, C-12) and the untested out-of-year tenancy (C-19) are
  sampled there.
- **Not read whole:** 93 `input` records were scanned rather than read (S8).
- No code was changed. D-1253.
