# W-351b — tax planning review: findings

Pass b of W-351 (`plans/W-351b.md`, approved C1a, C2a on 2026-12-05). The classes and severities are `plans/W-351.md`'s.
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

### Noted, not placed

- **Against parked W-082e (R2): two regimes can both stand elected for one year.**
  - Elections are kept per regime (`DraftService.recordElection`, `:297` – `:310`;
    `RegimeElectionHistory.elect`, `:73` – `:77`).
  - Acting on one draft of a year with regime X and another with regime Y records both. The assembler then hands both
    regimes to the engine as `IN_EFFECT` (`assemble/EngineInputsAssembler.java:143` – `:151`).
  - Archiving an acted-on draft withdraws nothing.
  - W-082e (BACKLOG, board K) owns the election's state branches, so this is written against it.
