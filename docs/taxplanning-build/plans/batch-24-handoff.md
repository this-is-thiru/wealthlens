# Batch 24 — hand-off to the builder (W-582; 2026-12-21; agy builds)

Claude plans and reviews; agy (Antigravity) builds. This file carries every rule you need: ignore any untracked `GEMINI.md` or
`AGENTS.md` that disagrees with it, and the repository's `CLAUDE.md` engineering standards apply. Build **only** `plans/W-582.md`
(D-1491, C1 – C5 as recommended). Not approved, do not build: W-599 – W-601.

**Before you start:** branch `m1.38` (PR #135); `git status` clean except `AGENTS.md` and `.DS_Store`. Read `plans/W-582.md`, D-1491,
and the two source files it cites. Run Maven normally (`./mvnw`); if it cannot open `~/.m2`'s lock, add
`-Dmaven.repo.local=/private/tmp/m2`. Integration tests need Docker: `orb start`, then prefix with
`DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`.

**Build — portfolio (C2)**
- A portfolio enum for the previous owner's route with the six codes of C1 (a fact, no tax meaning in it); search for an existing word first.
- `SecurityMovementRequest` gains an optional `previousOwnerAcquisition`, accepted only on a `GIFT`, `WILL`, `INHERITANCE` or `PARTITION`
  credit (refuse it elsewhere with a message naming the field). Stored on the movement, carried to the lot and to its sale rows as
  `previousOwnerAcquisition` everywhere `previousOwnerAcquisitionDate` is carried today (replay included).
- A merger's new lot (`CorporateActionEffects.convertAtRatio`, `:162`, `MERGER` only) records its source lot's route: `ON_EXCHANGE` for a
  `PURCHASE` lot with STT on acquisition paid, `ALLOTMENT` for an `IPO` lot or a `BONUS`/`DEMERGER` corporate-action lot, else `UNSTATED`.
  If the source lot does not carry what this needs, stop (R13).
- **V71** in `db/migration/portfolio/`: nullable text columns on `portfolio.` tables only (every `ALTER TABLE` names the `portfolio.` schema).
  Append it to `FlywaySchemaBaselineIntegrationTest`'s ordered list.
- **Runbook §1.66** in `docs/taxplanning-build/post-deployment-runbook.md`, in the form §1.59 had (`git show f04407d8:docs/taxplanning-build/post-deployment-runbook.md`):
  when, who, a read-only check before and after (the new columns exist and are nullable), safe to run twice, the way back; write
  `(D-?)` where the D-row goes.

**Build — taxengine and taxplanning (C1, C3 – C5)**
- `CapitalGainsInput.BucketFacts` gains the previous-acquisition code (non-blank; `UNSTATED` when absent). Move every constructor call
  (about 50 in tests: test-only fixes) and the two in main code (`CapitalGainsAdapter.java:126`, `HeldAssetsViewService.java:127`).
- The engine publishes it as item fact `capitalgains.previous.acquisition` beside `capitalgains.acquisition` (`CapitalGainsNode.java:90`).
- `CG-PART-LONG-NOTIFIED`, TY 2026-27 version only: one more `AnyOf` branch — acquisition `GIFT`, `WILL`, `INHERITANCE` or `PARTITION`, or
  `CORPORATE_ACTION` with corporate action `MERGER` — **and** previous acquisition `ON_EXCHANGE` or `ALLOTMENT`. Its `introducedBy` / `_note`
  quotes clause (b)(ix) verbatim from `sources/2026-12-19-grandfathering-and-notified-transfers.md` row 1. TY 2025-26 untouched.
- `UNSTATED` on such a sale: a notice naming `previousOwnerAcquisition` (find how IPO / ESOP refusals name their missing fact and reuse it).
- **C5:** relock 2026-27 as `rulepack-lock-recompute` describes (throwaway checksum test, deleted after); bump its law version once.
  Then grep `backend/src/test` (java and resources) for the old 2026-27 law version and checksum and update every hit's expected value
  only where it is that version string or checksum.

**Tests (hand figures)**
1. Gift: INFY credited as `GIFT`, previous owner `ON_EXCHANGE`, acquired 2019-06-03; sold on NSE 2026-08-10 with STT → TY 2026-27 bucket
   in the listed-equity long-term part. 2. Same, `UNSTATED` → refused with the notice. 3. `OFF_MARKET` → refused. 4. A merger lot whose
   source was an NSE purchase with STT paid → listed-equity part. 5. TY 2025-26, test 1's facts → refused as today. 6. STT paid both
   sides → `CG-PART-LONG-LISTED`, unchanged. 7. A movement carrying `previousOwnerAcquisition` on a `PURCHASE` credit → 400.

**Rules**
- Build only what the plan says. If the plan is wrong, stop, change nothing further and say what you found (R13).
- **Test-only fixes are yours (D-1454)**, listed in the report; never change an expected value except the relock's version and checksum strings.
- Run, and paste **every** class's "Tests run" line in full, for: your new test classes, `CapitalGainsInputTest`, `CapitalGainsNodeTest`,
  `CapitalGainsAdapterTest`, `RulePackLoadTest`, `PackJsonTest`, `FlywaySchemaBaselineIntegrationTest`, `SchemaPerModuleIntegrationTest`,
  `RunbookStatementsIntegrationTest`, `SecurityMovementIntegrationTest`, `WealthLensModulithTest`, `ArchitectureTest`; every class the
  relock grep finds; and `./mvnw validate`. Name classes; no package globs; **no full tier, no `-Pbenchmark`.**
- **Bite:** drop the new branch → test 1 fails. Revert byte for byte and paste the failure.
- Do not commit. Report "W-582 built" with the files changed, every test line, the bite and any test-only fixes.
