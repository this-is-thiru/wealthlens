# Batch 26 — hand-off to the builder (W-600; 2026-12-21; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it, and the repository's `CLAUDE.md` engineering standards apply. Build **only** `plans/W-600.md`
(D-1501, C1 – C4). **Start only after W-599 (batch 25) is committed on m1.40:** both relock the packs. Not approved: W-599b, W-600b, W-601.

**Before you start:** branch `m1.40`, W-599 committed, `git status` clean except `AGENTS.md` and `.DS_Store`. Read `plans/W-600.md`, D-1501.
Maven and Docker as in batch 24.

**Build — portfolio (C1, C2)**
- Follow `instrument_fund_shares` end to end (entity, repository, service, `InstrumentFundSharesAdminController`, how its facts reach the
  capital-gains bucket): a registry of business-trust units — stock code (unique) and kind `REIT` or `INVIT` (an enum; search for an existing word
  first) — registered, listed and removed at an admin route beside `/instrument-fund-shares`. Its request type, response type and validation as that
  route's. Add the requests to `api-collection` as the fund-shares ones are (push the submodule first; stage the gitlink with the item).
- **V72** in `db/migration/portfolio/`: `CREATE TABLE portfolio.…` (the schema named), unique stock code, the kind checked. Append it to
  `FlywaySchemaBaselineIntegrationTest`'s list and raise `SchemaPerModuleIntegrationTest`'s portfolio count by one.
- A sale of a registered instrument carries the registered kind on its `CapitalGainsBucket` (as fund shares are carried), and the bucket key
  keeps it apart from unregistered sales. Trades, lots and charges keep `AssetType.EQUITY`.
- **Runbook §1.67** (W-600, `(D-?)`): the table exists and is empty before any registration; read-only checks before and after; safe twice; the way back.

**Build — taxengine and taxplanning (C2, C3, C4)**
- `CapitalGainsAdapter` publishes `capitalgains.asset` `BUSINESS_TRUST` for a bucket carrying a registered kind, else the asset type as today.
  If the pack declares the codes `capitalgains.asset` may take, add `BUSINESS_TRUST` there.
- Both versions of `CG-PART-SHORT-LISTED` and `CG-PART-LONG-LISTED`: a `BUSINESS_TRUST` branch — the term, and STT on transfer `PAID` or
  `CHARGEABLE`; no acquisition-STT test. Each note quotes the clause already cited for the fund unit (E10 – E12 of
  `sources/2026-11-29-fund-classification.md`). `CG-TERM-LISTED-SECURITY` and `CG-COST-GRANDFATHER`: accept `BUSINESS_TRUST` beside `EQUITY`.
  If any of these rows tests the asset in a way this does not fit, stop (R13).
- **C4:** relock both packs (`rulepack-lock-recompute`), each law version once; grep `backend/src/test` (java and resources) for the old versions
  and checksums and update only those strings. Regenerate the pack review with `./mvnw test -pl backend -Dtest=PackReviewTest -Dpack.review.write=true`,
  read its diff and list every moved line in the report — only the four rows above may move; anything else, stop (R13).

**Tests (hand figures, 10 units):** TY 2026-27 bought 2024-05-10 at ₹300, sold on NSE 2026-08-10 at ₹350, STT on the sale only → long-term listed
part, gain ₹500; the same, unregistered → refused as today; bought 2026-01-05 → short-term listed part, ₹500; TY 2025-26 sold 2025-08-11 → long-term,
₹500; bought 2017-06-01 at ₹250, `QUOTED_HIGH` ₹320 on 2018-01-31, sold ₹350 → cost ₹320, gain ₹300; a sale without STT → refused; the route:
register, repeat (refused or idempotent as fund shares are), list, remove; a non-admin token → 403.

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- Test-only fixes are yours (D-1454), listed in the report; never change an expected value except the relock's version and checksum strings.
- Run and paste **every** class's "Tests run" line in full: your new test classes, the fund-shares route's test classes, `CapitalGainsAdapterTest`,
  `CapitalGainsNodeTest`, `CapitalGainsSummaryServiceTest`, `RulePackLoadTest`, `PackJsonTest`, `PackReviewTest`, `FlywaySchemaBaselineIntegrationTest`,
  `SchemaPerModuleIntegrationTest`, `RunbookStatementsIntegrationTest`, `RouteAccessIntegrationTest`, `ApiCollectionContractIntegrationTest`,
  `ResponseContractTest`, `RequestContractTest`, `WealthLensModulithTest`, `ArchitectureTest`, every class the relock grep finds, and `./mvnw validate`.
  Name classes; no package globs; **no full tier, no `-Pbenchmark`.**
- **Bite:** drop the long-term branch → the first test is refused. Revert byte for byte and paste the failure.
- Do not commit. Report "W-600 built" with the files changed, every test line, the pack-review diff, the bite and any test-only fixes.
