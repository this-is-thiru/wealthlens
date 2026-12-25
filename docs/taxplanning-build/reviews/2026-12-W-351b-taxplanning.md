# W-351b — tax planning review: findings

Pass b of W-351 (`plans/W-351b.md` (tag docs-history-m6), approved C1a, C2a on 2026-12-05). The classes and severities are `plans/W-351.md` (tag docs-history-m6)'s.
Every finding is stated from reading; its fix item's first step is a test that fails without the fix. No code is
changed in this pass. Paths are under `backend/src/main/java/com/thiru/wealthlens/taxplanning/` unless written whole.

## Slice S1 — profiles and workspaces (read 2026-12-05)

**Read whole:**
- `workspace/`: `DraftService`, `DraftInputs`, `EmployerYear`, `EvidenceHeld`, `ChapterViiiEvidence`,
  `DraftInputsMapper`, `JsonPatchApplier`, `DraftSaveRetry`, `FilingDraft`, `DraftRevision`,
  `RegimeElectionHistory`, `DraftStatus`, `DraftView`, `RevisionResponse`, the two repositories,
  `controller/DraftController`;
- `workspace/importing/`: `SalaryImportService`, `SalaryStructureWorkbook`, `SalaryImportDecisions`,
  `WorkbookRows`;
- `profile/`: `TaxProfileService`, `TaxProfileReferenceService`, `TaxpayerProfile`, `TaxpayerProfileRequest`,
  `FamilyMember`, `FamilyMemberRequest`, `ProfileFacts`, `Pan`, `Tan`, `BankAccount`, `ProfileErasure`, the
  repositories, the five reference requests and responses, the reference controller's routes.

**Read against:** the `taxplanning` migrations' indexes (V5, V13, V14, V22).

**Checked and holding:**
- **Ownership:** every draft path goes through `DraftService.owned` (`:354` – `:359`), then
  `TaxProfileService.owned`, which checks the email and that the profile is not held for erasure (`:53` – `:59`).
- **Two saves of one revision:**
  - the revision row is unique per draft;
  - a racing save's wait is bounded (`DraftService.java:190`);
  - a collision is retried, then answered 409 (`DraftSaveRetry.java:62` – `:83`).
- **JSON Patch:** only add, remove and replace are applied. `~1` is decoded before `~0`, as RFC 6901 orders
  (`JsonPatchApplier.java:103`), and every array position is bounded (`:90` – `:95`).
- **Evidence lists:** each is matched to its entries by equal length, so removing an entry without its evidence is
  refused (`EvidenceHeld.java:70` – `:75`).
- **Identifiers:** PAN and TAN are masked in every reference response. A PAN is unique among profiles not held for
  erasure (`V14__plain_personal_data.sql:9`).
- **Third parties:** a landlord or lender id a patch adds must be the profile's own (`DraftService.java:222` – `:232`).
- **Workbook imports:** a workbook is imported into a draft once, keyed by its SHA-256 (`DraftService.java:179` –
  `:185`; `DraftRevision.java:64` – `:70`).

### B-1 · S1 · class 4 (blind after another step) — removing an entry silently moves a link that names a later one → W-479

- **Where:**
  - An employer year names its employment by position (`EmployerYear.java:25`, `:41`). A third-party link names
    its tenancy, house or loan by position (`DraftInputs.java:61` – `:62`, `:121` – `:126`).
  - The checks run on the patched document (`DraftService.java:204` – `:206`), but refuse only a position past the
    end (`EmployerYear.java:159` – `:162`; `DraftInputs.java:108` – `:112`).
  - The Javadoc says "a stale position is refused, never moved" (`DraftInputs.java:84` – `:86`). Evidence lists
    avoid this by requiring equal lengths (`EvidenceHeld.java:70` – `:75`).
- **Input → wrong output:**
  - **Employments:** employments [A, B] with `employerYears` = [{employment 0, A's payslips and TDS}]. A patch
    removing `/entered/employments/0` is accepted, and A's payslips, TDS and joining date are now B's. The salary
    TDS projection (F12) reads them for B.
  - **Tenancies:** tenancies [T0, T1] with `tenancyLandlords` = [{tenancy 0, landlord L}]. Removing T0 makes L the
    landlord of T1, the particulars an employer is given for that tenancy (Rules 2026 r.205(2) Sl. 1).

### B-2 · S1 · class 7 (an aggregate not fed) — routes that answer a draft's inputs record no read → W-480

- **Where:** `DraftView` carries the whole inputs document (`DraftView.java:7` – `:13`). `GET /drafts/{draftId}`
  records the read (`DraftService.java:158` – `:162`), but these answer the same document and record nothing:
  - `POST /drafts/{draftId}/status` (`DraftController.java:82` – `:86`; `DraftService.changeStatus`, `:265` –
    `:285`);
  - `PATCH /drafts/{draftId}`, both its answer and its 409 body, which carries the draft as it stands
    (`DraftController.java:72` – `:80`, `:103` – `:105`);
  - the salary import's apply (`SalaryImportService.java:140`).
- **Input → wrong output:** a status change from READY to DRAFT answers every claim in the draft, medical spend and a
  dependant's disability among them, and `tax_access_log` gains no row. `DR 14` O1.1 asks for a row on every read
  (`protection/TaxAccessLog.java:10`).

### B-3 · S4 · classes 5 and 6 — "holds the portfolio" is checked then written, and every integrity failure reads as a taken PAN → W-481

- **Where:**
  - `TaxProfileService.save` reads the account's portfolio-holding profiles, then saves (`:83` – `:86`). No index
    makes the holder unique: `tax_profiles` has only `tax_profiles_email_idx` (V5:157) and `tax_profiles_pan_idx`
    (V14:9).
  - The catch answers every `DataIntegrityViolationException` as "A profile already holds the PAN …" (`:92` –
    `:94`). W-395d fixed the same shape for employers (`TaxProfileReferenceService.java:155` – `:164`).
- **Input → wrong output:**
  - Two saves at once, each setting `holdsPortfolio` on a different profile of one account, both pass the check. Two
    profiles then hold the portfolio, and its gains go to both, which D-442 exists to stop.
  - Any other integrity failure is answered 400 as a taken PAN.

### B-4 · S1 · class 9 (standards) — a bank account's "masked" number is stored as sent → W-482

- **Where:** `BankAccount`'s Javadoc says "only a masked number is held (`DR 15` F4)". `BankAccountRequest.applyTo`
  stores `maskedNumber` as sent, with no check, and `BankAccountResponse` answers it as stored.
- **Input → wrong output:** a client sending a full 14-digit account number as `maskedNumber` has it stored plain in
  `tax_bank_accounts.masked_number` and answered in full on every read.

### B-5 · S3 · class 2 (a match that cannot match) — a computed monthly cell refuses the whole salary workbook → W-483

- **Where:**
  - The workbook reader writes a numeric cell's full value (`SalaryStructureWorkbook.java:114`).
  - `SalaryImportService.rupees` refuses more than two decimals (`:206` – `:211`).
  - The amount is read for every row before its label is matched (`:82`), so the refusal fails the preview, where an
    unmatched row would only be returned.
- **Input → wrong output:** a sheet with no Annual Amount column whose Monthly Amount cell is `=100000/12` gives
  "8333.333333333334". The preview fails with "Row 2: the monthly amount is not a rupee figure", where `× 12` would
  have given ₹1,00,000.00.

### B-6 · S4 · class 9 → W-484 (a new Phase 4 row for tax planning's standards)

- **Formatting:** `DraftService.java:303` is indented as if outside the lambda it is in.
- **Inline names:** `RevisionResponse.java:8`, `:12` write `java.util.Optional` in full, the inline-name shape
  W-397d removed from `documents/` (§8 gap 20).

## Slice S2 — assembly, the portfolio bridge, computation (read 2026-12-05)

**Read whole:**
- `assemble/EngineInputsAssembler`;
- `portfolio/CapitalGainsAdapter`, `MoneyBridge`;
- `compute/`: `DraftComputationService`, `TdsProjectionService`, `DraftForecastService`, `EmployerEstimateService`,
  `DepartmentFiguresService`, `TracesCreditReconciliation`, `HeldAssetsViewService`, `CapitalGainsViewService`,
  `ComputationReportService`, `ThirdPartyParticulars`, `ParticularsOnFile`, `DraftClaimIntegrityService`,
  `DraftReconciliationService`, `DraftCalendarService`, `DraftComputationRepository`.

**Read in part:**
- `portfolio/service/CapitalGainsSummaryService.summaryFor`;
- the certificate layouts under `rulepacks/timeline/forms/certificates/`;
- `rulepacks/timeline/law/rules/CG-PART-LONG-NOTIFIED.json`.

**Not read (left for W-351e's sample):** `DraftClaimsService`, `DraftCompletenessService`,
`DraftDocumentChecklistService`, `DraftOnboardingService`, `DraftFirstFigureService`, `EvidencedFacts`,
`ChapterViiiCuts`, `HrSupportTable`, and the compute controllers.

**Checked and holding:**
- **Facts, not a term:** the bridge passes each bucket's facts and amounts, never portfolio's own term (D-305;
  `CapitalGainsAdapter.java:99` – `:114`).
- **Exact money:** `MoneyBridge` refuses an amount not exact to the paisa rather than rounding it (`:26` – `:37`).
- **Held trades:** a held trade blocks the gains being read (`CapitalGainsAdapter.java:75`).
- **Receipts:** a receipt is unique (`V13`, `tax_draft_computations_receipt_idx`). A listed or fetched computation
  is a recorded read (`DraftComputationService.java:225` – `:242`).
- **The TDS projection's regime:** it reads its regime from whichever estimate comes first (`TdsProjectionService.java:72`),
  but every estimate of one employer takes the same regime (`EmployerEstimateService.java:244` – `:246`).
- **One form per reconciliation:** the reconciliation reads one form a year, and only `FORM_130` has comparisons
  today.
- **W-351a's findings, read from the tax side:**
  - **W-474 reaches the engine.** A bucket's charges come from the trade-outcome rows
    (`CapitalGainsSummaryService.java:184`), so a demerged lot's sale reaches `RS-CG-CHARGE` with no acquisition
    charge.
  - **W-476 and W-478 do not.** The tax side reads `trade_outcomes`, not `transactions`, and XIRR is portfolio
    analytics.
- **Held lots read as purchases:** `HeldAssetsViewService.java:120` – `:121` passes every held lot as `PURCHASE`
  with no corporate action, though `AssetEntity` records `corporateActionType`. No term row reads either today: the
  only row naming BONUS or DEMERGER is `CG-PART-LONG-NOTIFIED`, a part-of-head row. This holds, and is noted here in
  case a term row comes to read them.

### B-7 · S2 · class 6 (one value standing for many) — the portfolio holder is taxed on every account holder's gains → W-485

- **Where:**
  - `EngineInputsAssembler.java:76` reads the gains for the profile that holds the portfolio, through
    `CapitalGainsAdapter.inputFor(email, year)` (`:74` – `:83`).
  - That reads every trade outcome of the account's email (`CapitalGainsSummaryService.java:74` – `:75`,
    `findByEmailAndSellDateBetween`), whatever its `account_holder` or `account_type`. Both are stored on
    `trade_outcomes` (`V9__portfolio.sql:91` – `:92`).
  - The held-lots view does the same: `HeldAssetsViewService.java:81` – `:83`, `findByEmail`.
  - The portfolio itself keeps holders apart: holdings are grouped by holder (W-273, D-558), and an import is per
    holder.
- **Input → wrong output:** one account trades for "Self" and for "Spouse". A ₹50,000 gain on the spouse's sale is in
  the holder profile's capital-gains head, and taxed as theirs. An `OUTSOURCED` account's sales are taxed the same way.
- **The decision this needs:** which holder, or which `account_type`, a profile's gains are. D-442 made "one profile
  holds the account's portfolio" without it.

### B-8 · S4 · class 9 (facts, not rules) — the TRACES check names the salary section in Java → W-486

- **Where:** `TracesCreditReconciliation.java:34` sets `SALARY_SECTION = "392"`, the 2025 Act's salary TDS section.
  Every employer line matches on it (`:71` – `:74`, `:103` – `:107`). The section legend itself is the layout's
  data (`TRACES_STATEMENT.json`).
- **Input → wrong output:**
  - A layout for a year under the 1961 Act, where salary TDS is s.192, would match no row. Every employer line would
    then read ₹0 deposited, and the verdict would be `MATERIAL_DIFFERENCE`.
  - The legend's `"392(7)"` code is also excluded by the exact match. Whether it is a salary credit is not read here;
    the fix item reads it.
- CLAUDE.md §4 makes a new legal constant in Java a defect. It came with W-455c2.

### B-9 · S4 · class 9 → W-484 (widened)

- **Side effect in a stream:** `DepartmentFiguresService.java:145` records each read inside `.peek`.
- **No caller:** `MoneyBridge.toTMoney` (`:40` – `:43`) exists only to throw. Its sole caller is its own test
  (`MoneyBridgeTest.java:50` – `:52`).

## Slice S3 — documents and isolation (read 2026-12-05)

**Read whole:**
- `DocumentService`, `ConfirmedRows`, `Corrections`;
- `parser/LabelMatch`;
- `assembly/EmployerAssembly`, `reconcile/Reconciliation`;
- `store/DocumentBytes`, `store/DocumentRemoval`, `store/TaxDocumentBytesRepository`;
- `isolation/IsolatedChild`, `ChildLimits`.

**Read in part:** `parser/Contradictions`'s cess check (`:180` – `:196`); the certificate layouts' `comparisons`.

**Not read (left for W-351e's sample):** the parser readings (`TableReading`, `DelimitedReading`,
`StatementReading`, `CertificateReading`, `HeadingMatch`, `PrintedText`, `Inference`, `CellReading`), the rest
of `Contradictions`, `MalwareScan`, and the stored entities.

**Checked and holding:**
- **Ownership:** another account's document, or a held profile's, is answered as absent
  (`DocumentService.java:148` – `:156`).
- **What a confirmation needs:**
  - the latest reading, which has not failed and is not already confirmed;
  - a PAN that is the profile's (`:107` – `:129`).
- **One upload per file:** the same bytes are stored once per profile, and a race between two uploads is caught
  (`:81` – `:94`). Bytes stored by the race's loser are swept by retention, which reads bytes "whether or not a
  document still names them" (`DocumentBytes.java:106` – `:110`).
- **Removal order:** confirmations, then readings, then documents, then bytes, in one transaction
  (`DocumentRemoval.java:30` – `:39`).
- **The child process:**
  - its environment is cleared, and heap and CPU are capped;
  - its sockets go to a dead proxy and no host name resolves;
  - it is killed in a `finally` (`IsolatedChild.java:50` – `:113`).

  The network is cut inside the JVM, not by the operating system; that gap is the owner's (D-770).

### B-10 · S3 · class 2 (a match that cannot match) — the one Part C is taken as the last employer's, whatever its period → W-487

- **Where:**
  - The assembly's mode is chosen by count alone: one Part C among several certificates is
    `LAST_EMPLOYER_CONSOLIDATED` (`EmployerAssembly.java:49` – `:51`).
  - `previousSalary` takes that Part C as the last employer's (`:102` – `:110`), and `Reconciliation.yearPartC`
    compares it as the whole year's (`:94` – `:99`).
  - Neither looks at the periods, which `periods` already reads (`:78` – `:99`).
- **Input → wrong output:** employer A (April – September) issued a full certificate with Part C, its row 1(e)
  rightly nil. Employer B (October – March) has only Part A uploaded so far.
  - The assembly gives ACTION_REQUIRED, "a previous employer's salary appears not to have been declared", against A.
  - The reconciliation compares A's half year with the whole year's computation, and reports the difference as
    `PREVIOUS_SALARY_UNDECLARED`, an employer's error.

### B-11 · S4 · class 9 (facts, not rules) — the ₹10 rounding tolerance is written in Java three times → W-486 (widened)

- **Where:**
  - `Reconciliation.java:28` – `:29`: `ROUNDING = Money.TEN`, citing `RATE-ROUND-002`;
  - `TracesCreditReconciliation.java:33`;
  - `Contradictions.java:191`, the cess check.
- **Why it matters:** the rounding step is rule data (`RuleRounding`). The law-in-code audit's G7 row says
  `Money.TEN` is "used by P1 only" (`reviews/2026-10-21-law-in-code-audit.md:83`), which these make stale.

### B-12 → W-480 (widened)

- **Where:** `DocumentService.confirm` answers the reading (`ParseView` with every field) and records no read
  (`:107` – `:134`), whereas `parse` records one (`:100` – `:105`).

### B-13 · S4 · classes 5 and 9 → W-484 (widened)

- **No tie-break:** `DocumentService.latest` (`:158` – `:161`) and `DraftReconciliationService` (`:115`) take the
  latest reading by `startedAt` alone. `DepartmentFiguresService` breaks a tie by id (`:172` – `:173`).
- **The reply cap:** `IsolatedChild` checks the reply against its cap only when the read has already finished
  (`:95`). A reply of cap + 1 bytes still being read when the child exits 0 is answered (`:104`); the strict JSON
  read then refuses it as "not understood".

## Slice S4 — protection, erasure, jobs, Gazette (read 2026-12-05)

**Read whole:**
- `protection/TaxAccessLog`, `ReadSubject`;
- `erasure/TaxAccountErasure`;
- `jobs/ProfileRemoval`, `DraftRemoval`, `RetentionPurge`, `DocumentRetention`, `ThirdPartyRetention`,
  `ParseDocuments`, `StalenessSweep`, `AutoArchive`, `LogErasure`, `AccountErasure`, `TaxJobRunner`,
  `JobContext`, `JobFailure`;
- `gazette/GazetteWatch`, `GazetteMatcher`, `GazetteWatchService`.

**Checked against:** every `CREATE TABLE` of `db/migration/taxplanning` (V5: 21 tables; V10: 5).

**Checked and holding:**
- **Every table with a person's data is reached by erasure.** `ProfileRemoval.remove` (`:53` – `:73`) deletes:
  - drafts with their revisions and computations;
  - documents with their readings, confirmations and bytes;
  - family members, employers, landlords, lenders, bank accounts, workspaces and the regime election history;
  - the access records naming any of these.

  `TaxAccountErasure.erase` (`:47` – `:54`) adds what is kept by email: computations, the person's reads and their
  profile-erasure records.
- **Every access-log subject is erased with its profile.** The subject ids written are:
  - PROFILE and FAMILY_MEMBERS: the profile id;
  - DRAFT and DRAFT_REVISION: the draft id;
  - COMPUTATION: the receipt;
  - DOCUMENT: the document id.

  `ProfileRemoval` collects every one of these (`:54` – `:63`).
- **A held profile is left alone** by `ParseDocuments` (`:74` – `:76`), `StalenessSweep` (`:62` – `:64`) and
  `AutoArchive` (`:46` – `:52`). `RetentionPurge` erases it before anything else, and completes its erasure record
  first (`:87` – `:101`).
- **Retention spans come from the rule pack**, and a year without one is refused and kept (`RetentionPurge.java:72` –
  `:75`, `DocumentRetention.java:43` – `:47`).
- **Every job stops when it loses its lease**, and every job is safe to run again.
- **The Gazette watch's cursor only moves past a copy it has read**, and a lead is recorded once
  (`GazetteWatch.java:65` – `:110`).
- **The latest computation** is chosen in a total order (`StalenessSweep.java:38` – `:40`).
- **Columns:** the app checks every entity against the schema at start (D-963), so a column name that does not exist
  (class 3) cannot ship.

### B-14 · S3 · classes 1 and 9 — the jobs' dead letter grows each day, unread and never erased → W-488

- **Where:** `JobContext.refuse` saves a `tax_job_failures` row (`:35` – `:43`). Nothing in `src/main` reads or
  deletes one: `JobFailureRepository` is used only to save. Neither erasure nor `LogErasure` reaches the table.
- **Input → wrong output:** a refusal recurs on every run. Examples:
  - a tax year with no shipped pack (`RetentionPurge.java:74`, `DocumentRetention.java:45`, `StalenessSweep.java:73`);
  - a landlord or lender with no audit date (`ThirdPartyRetention.java:48`);
  - the Gazette watch with no cursor (`GazetteWatch.java:56`).

  Each writes one more row a day, without end. The rows name drafts, documents, landlords and lenders by id, and
  outlive them.
- **Why it matters:** the "dead letter … kept for the owner to act on" (`JobFailure.java:17`) has no route to the owner.

### B-15 · S4 · class 6 (one value standing for many) → W-484 (widened)

- **Where:** `GazetteWatch.record` notes "not a readable PDF; open it" (`:95` – `:97`) for every
  `UncheckedIOException` from `GazetteMatcher.match`. That also covers a child that ran out of time or was refused
  (`GazetteMatcher.java:65`), and a reply it could not understand (`:86`).
- **Effect:** the lead's stored note gives the wrong cause; the true one is only in the log.

## Close

- **The four slices are read.** The 15 findings are placed:
  - B-1 – B-15 → W-479 – W-488;
  - widened: W-480 (B-12), W-484 (B-9, B-13, B-15) and W-486 (B-11).
- **Phase 1:** W-479, W-480, W-482, W-483, W-485, W-486, W-487 and W-488.
- **Phase 4:** W-481 and W-484.
- **W-485 waits on the owner:** which account holder or account type a profile's gains belong to.
- **Left for W-351e (tests):** the parser readings were not read; their tests are sampled there.
- No code was changed. D-1252.

### Noted, not placed (S1 – S4)

- **Against parked W-082e (R2): two regimes can both stand elected for one year.**
  - Elections are kept per regime (`DraftService.recordElection`, `:297` – `:310`;
    `RegimeElectionHistory.elect`, `:73` – `:77`).
  - Acting on one draft of a year with regime X and another with regime Y records both. The assembler then hands both
    regimes to the engine as `IN_EFFECT` (`assemble/EngineInputsAssembler.java:143` – `:151`).
  - Archiving an acted-on draft withdraws nothing.
  - W-082e (BACKLOG, board K) owns the election's state branches, so this is written against it.
