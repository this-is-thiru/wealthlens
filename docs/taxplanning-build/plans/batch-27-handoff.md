# Batch 27 — hand-off to the builder (W-607; 2026-12-21; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it, and the repository's `CLAUDE.md` engineering standards apply. Build **only** `plans/W-607.md`
(D-1510, C1 – C4). Test data and a tool only: no file under `backend/src/main` changes. Not approved: W-599b, W-600b, W-600c, W-601b.

**Before you start:** branch `m1.41`, `git status` clean except `AGENTS.md` and `.DS_Store`. Read `plans/W-607.md`, D-1510, D-777 (W-259).
Maven and Docker as in batch 24 (no integration class is needed here).

**Build**
- **C1:** in `docs/taxplanning-build/tools/zz_synthetic_spike_test.java.txt`, build the inputs as
  `plain.entered().withEmployments(List.of(employment))` (`EnteredFacts.withEmployments`, `EnteredFacts.java:333`) in place of the positional
  `new EnteredFacts(…)`; drop imports and locals that then go unused.
- **C2:** add `backend/src/test/resources/rulepacks-synthetic/timeline/exec/declarations/NET_AGRICULTURAL_INCOME.json`: the shipped
  `exec/declarations/NET_AGRICULTURAL_INCOME.json`'s code, question and answer kind, validity `{"from": "2099-04-01"}`, provenance shaped as
  `SYNTHETIC_AMOUNT.json`'s, and a `_note` saying it is copied from the shipped declaration for the W-146 synthetic pack because the copied
  `RATE-AGRICULTURAL-*` rows read it — not law, never shipped.
- **C3:** from the repo root run `python3 -I docs/taxplanning-build/tools/w146_synthetic_pack.py .`, then the docstring's lock steps: copy the
  spike to `backend/src/test/java/com/thiru/wealthlens/taxengine/rules/timeline/ZzSyntheticSpikeTest.java`, delete
  `backend/target/test-classes/rulepacks-synthetic`, run
  `./mvnw test -pl backend -Dtest=ZzSyntheticSpikeTest -Dcheckstyle.skip -Dspotless.check.skip=true -Djacoco.skip=true` (it fails by design and
  prints each year), then **delete the spike test**. Expect 12 changed and 29 new files under `rulepacks-synthetic/timeline` (the probe's list is in
  D-1510) and the three locks rewritten. Any other file moving, or a year printing `INVALID`: stop (R13).
- `DeclarationProjectionTest`: its four expected catalogues gain `NET_AGRICULTURAL_INCOME` — the only expected values you may change.
- **C4:** in the generator's docstring, after "Run once per change to this file", add that the same full run (generator, then spike) is made
  whenever an item changes a shipped rule the synthetic pack copies — never a hand edit of a synthetic file (W-607, D-1510).

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- Test-only fixes are yours (D-1454), listed in the report; never change an expected value except the four above.
- Run and paste **every** class's "Tests run" line in full: `SyntheticPackGeneratorTest`, `SyntheticPackTest`, `DeclarationProjectionTest`,
  `ItrFormReferencesTest`, `ItrFormCoverageTest`, `ItrFormProjectionTest`, `PackReviewTest`, `TaxYear2025RulePackTest`, `RulePackLoadTest`,
  and `./mvnw validate`. Paste the spike's printed lines for 2099, 2100 and 2101. Name classes; no package globs; **no full tier, no `-Pbenchmark`.**
- **Bite:** remove the synthetic declaration and rerun the spike → "Pack 2101-02 has 4 unresolved reference(s)". Restore it byte for byte, paste the failure,
  and delete the spike again.
- `git status` at the end: no `ZzSyntheticSpikeTest.java`, nothing under `backend/src/main`.
- Do not commit. Report "W-607 built" with the files changed, every test line, the spike's output, the bite and any test-only fixes.
