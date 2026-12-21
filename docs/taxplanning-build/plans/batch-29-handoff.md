# Batch 29 — hand-off to the builder (W-581; 2026-12-21; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it; the repository's `CLAUDE.md` engineering standards apply. Build **only** `plans/W-581.md` (D-1515,
C1 – C4). Not approved: W-609, W-608, W-599b, W-600b, W-600c, W-601b. Start only once W-590 (batch 28) is committed.

**Before you start:** branch `m1.41`, `git status` clean except `AGENTS.md` and `.DS_Store`. Read `plans/W-581.md`, D-1515, D-1403 (W-526), D-1409 (W-576).

**Build**
- **C1:** `SecurityMovementService` — delete the ESOP refusal (`:467-470`) and its message; keep `acquisitionModeOf` if still called, else remove it.
- **C2:** `CapitalGainsInput` gains `giftsMade` (`@JsonInclude(NON_EMPTY)`, empty by default; each: asset kind, acquisition mode, quantity, date
  given); portfolio publishes the donor's `GIFT` movements in the year; `CapitalGainsAdapter` maps them. Fingerprints of an input with no
  gift must not move.
- **C3:** rule set `RS-CG-GIFT-TRANSFER` in `timeline/law/rule-sets.json` — `AT_MOST_ONE`, `REGIME_AND_CONDITIONS`, `_note` citing F(No.2)A 2024
  s.19 (2024/256436 p.23) and 2025 s.70(1)(b) (2025/265620 p.109), saying no shipped year has a row (D-1515). The capital-gains node evaluates it
  per gift with `capitalgains.asset`, `capitalgains.acquisition`, `capitalgains.transferred.on` (the gift date), as `RS-CG-NOT-COMPUTED` is
  evaluated per bucket; a row reached refuses the year: "The gift of <qty> <asset> acquired as <mode> on <date> is a transfer under this
  year's law; its gain is not computed yet". Relock both packs (`run_relock.sh`); synthetic pack: generator, then spike, then delete it (W-607).
  Coverage/catalogue entries the guards ask for. Close the ESOP row in `reviews/2026-10-21-law-in-code-audit.md` if one exists (cite D-1515).

**Tests** (`method_whenCondition_expectedResult`, `// Given // When // Then`, `MoneyAssert`): plan figures 1 – 3; the existing test that
expects "ESOP shares cannot be gifted" changes to expect the gift recorded — the only expected value you may change.
**Bite:** a synthetic `RS-CG-GIFT-TRANSFER` row on `capitalgains.acquisition = ESOP` → figure 2 refuses; paste it, revert byte for byte.

**Rules**
- Build only what the plan says; a wrong plan → stop and report (R13). Test-only fixes are yours (D-1454), listed.
- Run and paste every "Tests run" line: `SecurityMovementServiceTest`, `HoldingReplayTest`, `CapitalGainsAdapterTest`, `CapitalGainsInputTest`,
  `InputsFingerprintTest`, `CapitalGainsNodeTest`, `CapitalGainsSummaryServiceTest`, `ComputedTaxJsonTest`, `PackReviewTest`,
  `TaxYear2025RulePackTest`, `RulePackLoadTest`, `SyntheticPackGeneratorTest`, `SyntheticPackTest`, `CoverageBacklogTest`, `T1SlabAndRebateTest`,
  every integration class that names `gift` (grep `-il gift backend/src/test/java/**/integration`), `WealthLensModulithTest`, `ArchitectureTest`,
  `./mvnw validate`. Grep `src/test` for "ESOP shares cannot be gifted" first. No full tier, no `-Pbenchmark`.
- Do not commit. Report "W-581 built" with files, every test line, the bite and any test-only fixes.
