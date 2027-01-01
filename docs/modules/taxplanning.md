# Module `tax.planning` — profiles, drafts, computations, documents and tax operations

> Written from the code at `review/taxplanning`; every claim cites the line it was read from, and a bare path is under
> `src/main/java/com/thiru/wealthlens/tax/planning/`. Template: `docs/taxplanning-build/plans/W-357b.md` (tag `docs-history-m3`) C2a. The module is
> written in four parts (D-923): boundary, profiles, workspaces, drafts and salary import (W-357b10a, D-924); assembly, portfolio
> bridge, computation, advisory views and report (W-357b10b, D-925); documents and isolation (W-357b10c, D-926); protection, erasure,
> jobs and the Gazette watch (W-357b10d, D-927). The doc is complete.

## 1. Purpose

`tax.planning` is the application layer for Indian income-tax planning (`package-info.java:1` – `:7`). It owns persistence,
access checks, and HTTP endpoints for:
- **Taxpayer profiles and reference records** (`profile/`, `enums/`): individuals and HUFs, their family members, employers,
  landlords, lenders and bank accounts.
- **Tax-year workspaces, versioned filing drafts and salary workbook import** (`workspace/`, `workspace/importing/`): per-year
  drafts carrying the engine's own input model, append-only revisions with optimistic concurrency, draft status transitions,
  regime-election history, and isolated `.xlsx` salary-structure import.
- **Assembly, portfolio bridging, computations, advisory views and PDF reports** (`assemble/`, `portfolio/`, `compute/` —
  W-357b10b).
- **Uploaded certificates, child-process isolation, parsing and reconciliation** (`documents/`, `isolation/` — W-357b10c).
- **Access logging, profile/account erasure, scheduled/on-demand jobs and Gazette watch** (`protection/`, `erasure/`, `jobs/`,
  `gazette/`, `controller/` — W-357b10d).

All tax calculations are delegated to `tax.engine`, which is pure and fetches nothing (`package-info.java:5` – `:6`).

## 2. Boundaries

- **Part of the `CLOSED` module `tax`** (W-690, D-1655; it was the module `taxplanning`), `allowedDependencies = {"shared", "identity :: *",
  "tax.engine :: *", "portfolio :: *"}` (`tax/package-info.java`). Its tables are in the schema `tax` (W-694).
- **No `@NamedInterface`:** no other module imports `com.thiru.wealthlens.tax.planning` (grep: 0 external importers).
- **URL prefix:** `/api/v1/{zone}/tax` — `tax.planning` maps to module segment `tax` (`shared/web/ApiZones.java:26` – `:27`, `:33` –
  `:36`).
- **Part one's cross-module uses:**
  - `shared`: `@MeApi`, `@CallerEmail`, `BadRequestException`, `AuditableEntity`, `CreatedWithId`, `EncryptedField`,
    `SearchableIdentifier`, `IdentifierDigest`, `TCollectionUtil.DATE_FORMAT`.
  - `tax.engine`: `TaxCalculator` (`declarations`, `requireAsked`, `payLineComponents`), input types (`EnteredFacts`,
    `FilingFacts`, `LedgerSnapshot`, `Declaration`, `FairMarketValueBasis`, `FamilySnapshot.Relationship`, `Tenancy`, `Journey`,
    `QualifyingPayment`), `ResidentialStatus`, `DisabilitySeverity`, `TaxYearId`, `ComponentCode`, `DeclarationCode`, `Money`,
    `DeclarationQuestion`, `PayLineComponent`.

- **Part two's cross-module uses:**
  - `portfolio`: `CapitalGainsSummaryService` and its read-model (`CapitalGainsSummary`, `CapitalGainsBucket`, `CapitalGainsAmounts`,
    `SideCharges`, `TradeVenue`; `portfolio/CapitalGainsAdapter.java:3` – `:8`); `OpenLotsService` and `OpenLot` (`HeldAssetsViewService`; W-693).
  - `tax.engine`: `TaxCalculator` (`compute`, `billWithRoomsFilled`, `compareRegimes`, `chooseForm`, `optimise`, `defaultRegime`,
    `packVersions`, `ruleChecksums`, `verificationLevels`, `instrumentCitations`, `computationSentences`, `reportSentences`,
    `evidenceSentences`, `claimSentences`, `priceClaims`, `claimPlaybooks`, `priceDeductionRoom`, `priceRentRoom`, `regimeElection`,
    `termIfSold`, `certificate`, `salaryCertificateLaw`), `EngineInputs`, `CapitalGainsInput`, `Assessee` (`Individual`, `Huf`),
    `FamilySnapshot`, `RegimeElectionSnapshot`, `ElectionState`, `TemporalContext`, `AllocationSpace`, `ProvidentFundTerms`,
    `EmployerFund`, `ComputedTax`, `ItrFormChoice`, `Optimisation`, `RegimeComparison`, `ClaimPlaybook`, `PricedClaim`, `RoomFamily`.
  - `shared`: `ExcelWorkbooks` / `ExcelSheet` / `ExcelColumn` (`compute/HeldAssetsWorkbook.java:3` – `:5`), `FinancialYear`
    (`portfolio/CapitalGainsAdapter.java:9`), `TLocalDateTime.COMPLETE_DATE_TIME_FORMAT` (`compute/ComputationListing.java:4`).

## 3. Routes

Every route in parts one to three, and the erasure route of part four, is in the `me` zone (`@MeApi`, prefix `/api/v1/me/tax`), taking the authenticated user from `@CallerEmail`; part four's other three are admin routes.

### Profiles and reference records (`profile/controller/`)

Replacing a family member, employer, landlord or lender with `pan` left out or blank keeps the PAN on file, which is only ever shown
masked; `removePan: true` removes it (`profile/ProfileFacts.java`, W-740). The taxpayer's own `pan` and an employer's `tan`, left out or blank, are kept alike, and
cannot be removed, since each is required (W-760).

| Method and path | Body → answer | Where |
|---|---|---|
| `POST /api/v1/me/tax/profiles` | `@Valid TaxpayerProfileRequest` → `TaxpayerProfileResponse` (PAN masked) | `profile/controller/TaxProfileController.java:21` – `:31` |
| `GET /api/v1/me/tax/profiles` | → `List<TaxpayerProfileResponse>` (active profiles only; logs `PROFILE` read per profile) | `profile/controller/TaxProfileController.java:33` – `:36`; `profile/TaxProfileService.java:36` – `:41` |
| `GET /api/v1/me/tax/profiles/{profileId}` | → `TaxpayerProfileResponse` (logs `PROFILE` read) | `profile/controller/TaxProfileController.java:38` – `:41`; `profile/TaxProfileService.java:44` – `:48` |
| `PUT /api/v1/me/tax/profiles/{profileId}` | `@Valid TaxpayerProfileRequest` → `TaxpayerProfileResponse` | `profile/controller/TaxProfileController.java:43` – `:47` |
| `POST /api/v1/me/tax/profiles/{profileId}/family-members` | `@Valid FamilyMemberRequest` → `FamilyMemberResponse` (PAN masked) | `profile/controller/TaxProfileReferenceController.java:29` – `:39` |
| `GET /api/v1/me/tax/profiles/{profileId}/family-members` | → `List<FamilyMemberResponse>` (logs `FAMILY_MEMBERS` read) | `profile/controller/TaxProfileReferenceController.java:41` – `:44`; `profile/TaxProfileReferenceService.java:47` – `:51` |
| `PUT /api/v1/me/tax/profiles/{profileId}/family-members/{id}` | `@Valid FamilyMemberRequest` → `FamilyMemberResponse` | `profile/controller/TaxProfileReferenceController.java:46` – `:50` |
| `DELETE /api/v1/me/tax/profiles/{profileId}/family-members/{id}` | deletes it; 400 naming the draft where one names it, or names members by position (W-748); `refusal` gives the `reason`, `draftId`, `label` and `taxYearStart` (W-820) | `profile/controller/TaxProfileReferenceController.java`; `jobs/ProfileReferenceRemoval.java` |
| `POST /api/v1/me/tax/profiles/{profileId}/employers` | `@Valid EmployerRequest` → `EmployerResponse` (TAN and PAN masked) | `profile/controller/TaxProfileReferenceController.java:52` – `:55` |
| `GET /api/v1/me/tax/profiles/{profileId}/employers` | → `List<EmployerResponse>` | `profile/controller/TaxProfileReferenceController.java:57` – `:60` |
| `PUT /api/v1/me/tax/profiles/{profileId}/employers/{id}` | `@Valid EmployerRequest` → `EmployerResponse` | `profile/controller/TaxProfileReferenceController.java:62` – `:66` |
| `DELETE /api/v1/me/tax/profiles/{profileId}/employers/{id}` | deletes it (W-748) | `profile/controller/TaxProfileReferenceController.java`; `jobs/ProfileReferenceRemoval.java` |
| `POST /api/v1/me/tax/profiles/{profileId}/landlords` | `@Valid LandlordRequest` → `LandlordResponse` (PAN masked) | `profile/controller/TaxProfileReferenceController.java:68` – `:71` |
| `GET /api/v1/me/tax/profiles/{profileId}/landlords` | → `List<LandlordResponse>` | `profile/controller/TaxProfileReferenceController.java:73` – `:76` |
| `PUT /api/v1/me/tax/profiles/{profileId}/landlords/{id}` | `@Valid LandlordRequest` → `LandlordResponse` | `profile/controller/TaxProfileReferenceController.java:78` – `:82` |
| `DELETE /api/v1/me/tax/profiles/{profileId}/landlords/{id}` | deletes it; 400 naming the draft where one names it (W-748); `refusal` as for a family member (W-820) | `profile/controller/TaxProfileReferenceController.java`; `jobs/ProfileReferenceRemoval.java` |
| `POST /api/v1/me/tax/profiles/{profileId}/lenders` | `@Valid LenderRequest` → `LenderResponse` (PAN masked) | `profile/controller/TaxProfileReferenceController.java:84` – `:87` |
| `GET /api/v1/me/tax/profiles/{profileId}/lenders` | → `List<LenderResponse>` | `profile/controller/TaxProfileReferenceController.java:89` – `:92` |
| `PUT /api/v1/me/tax/profiles/{profileId}/lenders/{id}` | `@Valid LenderRequest` → `LenderResponse` | `profile/controller/TaxProfileReferenceController.java:94` – `:98` |
| `DELETE /api/v1/me/tax/profiles/{profileId}/lenders/{id}` | deletes it; 400 naming the draft where one names it (W-748); `refusal` as for a family member (W-820) | `profile/controller/TaxProfileReferenceController.java`; `jobs/ProfileReferenceRemoval.java` |
| `POST /api/v1/me/tax/profiles/{profileId}/bank-accounts` | `@Valid BankAccountRequest` → `BankAccountResponse`. Setting `nominatedForRefund` to true clears the mark on this profile’s other accounts. Otherwise they keep their marks. | `profile/controller/TaxProfileReferenceController.java:100` – `:103` |
| `GET /api/v1/me/tax/profiles/{profileId}/bank-accounts` | → `List<BankAccountResponse>` | `profile/controller/TaxProfileReferenceController.java:105` – `:108` |
| `PUT /api/v1/me/tax/profiles/{profileId}/bank-accounts/{id}` | `@Valid BankAccountRequest` → `BankAccountResponse`. Setting `nominatedForRefund` to true clears the mark on this profile’s other accounts. Otherwise they keep their marks. | `profile/controller/TaxProfileReferenceController.java:110` – `:114` |
| `DELETE /api/v1/me/tax/profiles/{profileId}/bank-accounts/{id}` | deletes it (W-748) | `profile/controller/TaxProfileReferenceController.java`; `jobs/ProfileReferenceRemoval.java` |

### Workspaces, drafts and salary import (`workspace/controller/`)

| Method and path | Body / headers → answer | Where |
|---|---|---|
| `GET /api/v1/me/tax/profiles/{profileId}/workspaces/{taxYear}` | → `WorkspaceResponse` (creates the workspace on first asking) | `workspace/controller/DraftController.java:45` – `:48`; `workspace/DraftService.java:52` – `:65` |
| `GET /api/v1/me/tax/profiles/{profileId}/workspaces/{taxYear}/drafts` | → `List<DraftView>` (logs `DRAFT` read per draft) | `workspace/controller/DraftController.java:50` – `:53`; `workspace/DraftService.java:76` – `:80` |
| `POST /api/v1/me/tax/profiles/{profileId}/workspaces/{taxYear}/drafts` | `NewDraftRequest` (`label`; `copyOf`, a draft of the same profile and year whose entries the new one starts with, W-763) → `DraftView` + `ETag: "rev-0"`; 400 for a year held for capital gains only (W-749) | `workspace/controller/DraftController.java:55` – `:59`, `:107` – `:113` |
| `GET /api/v1/me/tax/tax-years` | → `List<TaxYearChoices>`: each year a draft can be made for, its regimes, the kinds of return its forms serve (W-706), and `filing`: the days a return is due by, each with who it is for, and the last day for a late or a revised one, from `RETURN-DUE-DATE` (`tax/engine/api/FilingDates.java`, W-761) | `workspace/controller/TaxYearController.java`; `tax/engine/api/TaxLaw.java` (`taxYears`) |
| `GET /api/v1/me/tax/tax-years/{taxYearStart}/pay-choices` | → `PayChoices`: the pay that may move, the employer's funds that may move and the employee's own contributions that may rise in that year, each a code and a name from the rule pack; the provident fund is not listed, since it follows basic pay (W-814) | `workspace/controller/TaxYearController.java`; `tax/engine/api/TaxLaw.java` (`payChoices`) |
| `GET /api/v1/me/tax/declarations/{taxYear}` | → `List<DeclarationQuestion>` (empty when no pack ships for the year; no access log) | `workspace/controller/DraftController.java:62` – `:65`; `workspace/DraftService.java:71` – `:73`; `tax/engine/api/TaxCalculator.java:606` – `:615` |
| `GET /api/v1/me/tax/drafts/{draftId}` | → `DraftView` + `ETag: "rev-N"` (logs `DRAFT` read) | `workspace/controller/DraftController.java:67` – `:70`; `workspace/DraftService.java:141` – `:145` |
| `PATCH /api/v1/me/tax/drafts/{draftId}` | `If-Match: "rev-N"` + `JsonNode` (RFC 6902 patch array) → `DraftView` + new `ETag`, or **409** `DraftConflict` + current `ETag` (`reason` `MOVED_ON`, `NOT_EDITABLE` or `SAVE_NOT_FINISHED`, W-822) | `workspace/controller/DraftController.java:72` – `:80`, `:103` – `:121` |
| `POST /api/v1/me/tax/drafts/{draftId}/status` | `@Valid DraftStatusRequest` (`status`, optional `regimeCode`) → `DraftView` + `ETag`; a status that cannot follow is a 400 with `refusal.reason` `STATUS_CANNOT_FOLLOW` (W-822) | `workspace/controller/DraftController.java:82` – `:86` |
| `POST /api/v1/me/tax/drafts/{draftId}/primary` | → `WorkspaceResponse` | `workspace/controller/DraftController.java:88` – `:91` |
| `PUT /api/v1/me/tax/drafts/{draftId}/label` | `@Valid DraftLabelRequest` (`label`) → `DraftView` + the same `ETag`; any status (W-747) | `workspace/controller/DraftController.java`; `workspace/DraftService.java`, `rename` |
| `DELETE /api/v1/me/tax/drafts/{draftId}` | deletes it with its versions and computations; 400 where it was ever marked as filed (W-747); `refusal.reason` `FILED_IS_KEPT` (W-822) | `workspace/controller/DraftController.java`; `jobs/DraftDeletion.java` |
| `GET /api/v1/me/tax/drafts/{draftId}/revisions` | `Pageable` → `PagedModel<RevisionResponse>` (the latest save first, each with `savedAt`; W-744) | `workspace/controller/DraftController.java:93` – `:96`; `workspace/DraftService.java:219` – `:223` |
| `GET /api/v1/me/tax/drafts/{draftId}/revisions/{number}` | → `JsonNode` (inputs from the revision's stored full state, or an old patch replay; logs `DRAFT_REVISION` read; 400 when an old revision predates entry ids and cannot be shown exactly, W-578; `refusal.reason` `REVISION_TOO_OLD`, W-867) | `workspace/controller/DraftController.java:98` – `:101`; `workspace/DraftService.java` |
| `POST /api/v1/me/tax/drafts/{draftId}/salary-import` | `multipart/form-data` part `file` (`.xlsx`) → `SalaryImportPreview` (stores nothing); a row named as a total whose amount is the sum of the rows above it is under `totals` and needs no decision (`workspace/importing/SheetTotals.java`, W-802); a returned row has a `code` beside its `why` (W-920); a workbook not read is a 400 with `refusal.reason` (`SalaryImportRefusal`, W-858) | `workspace/controller/SalaryImportController.java:32` – `:36` |
| `POST /api/v1/me/tax/drafts/{draftId}/salary-import/apply` | `If-Match: "rev-N"` + `multipart/form-data` parts `file` and `decisions` (`SalaryImportDecisions`) → `DraftView` + new `ETag`, or **409** `DraftConflict` + current `ETag`; a workbook imported before is a 400 with `refusal.reason` `WORKBOOK_ALREADY_IMPORTED` and the `revision` (W-822); rows in the way are in `refusal.rows` with the `reason` (W-858) | `workspace/controller/SalaryImportController.java:38` – `:47` |

### Computations, advisory views, reports and held assets (`compute/controller/`)

| Method and path | Body / params → answer | Where |
|---|---|---|
| `POST /api/v1/me/tax/drafts/{draftId}/compute` | `Map<String, String>` (`regime`) → `DraftComputationView` (stored in `tax_draft_computations`, clears draft staleness); a trade or a missing last day to file that stands in the way is a 400 with `refusal`: `reason`, `stockCode`, `tradedOn`, `transactionId` (W-819) and `stockName` (W-930), here and on every other route that computes the draft | `compute/controller/DraftComputationController.java:70` – `:74`; `compute/DraftComputationService.java:84` – `:109` |
| `POST /api/v1/me/tax/profiles/{profileId}/workspaces/{taxYear}/first-figure` | `@Valid DraftFirstFigureRequest` (`label`, `grossPay`, `dueDate`) → `DraftFirstFigure` (creates draft, patches step 1, computes and stores every compared regime) | `compute/controller/DraftComputationController.java:76` – `:80`; `compute/DraftFirstFigureService.java:41` – `:52` |
| `POST /api/v1/me/tax/profiles/{profileId}/workspaces/{taxYear}/first-figure/preview` | `@Valid FirstFigurePreviewRequest` (`grossPay`, `dueDate`) → `FirstFigurePreview`: the same figures under each regime, with no draft, computation or receipt kept; the first figure is run and rolled back (W-757) | `compute/DraftFirstFigurePreview.java` |
| `POST /api/v1/me/tax/drafts/{draftId}/compare-regimes` | → `DraftRegimeComparison` (read-only, nothing stored) | `compute/controller/DraftComputationController.java:82` – `:85`; `compute/DraftComputationService.java:138` – `:146` |
| `POST /api/v1/me/tax/drafts/{draftId}/what-if` | `If-Match`, JSON Patch as `PATCH …/drafts/{draftId}` takes → `DraftWhatIf`: the tax before and after the change, as the person stands and under the cheapest regime (W-939; read-only, nothing stored); 409 where the draft has moved on | `compute/controller/DraftComputationController.java`; `compute/DraftComputationService.java` |
| `POST /api/v1/me/tax/drafts/{draftId}/sale-what-if` | `@Valid SaleWhatIfRequest` (`stockCode`, `brokerName`, `exchangeName`, `quantity`, `price`, `soldOn`, today when left out) → `SaleWhatIf`: the tax before and after a sale, its gain by lot, its charges and what is left in hand (W-957), and the same sale on the first day all of its units are long-term, or why there is none to compare (W-958). `portfolio`'s `SaleTrial` makes the sale in a transaction always rolled back, so nothing is kept; a sale that would be refused, or wait for an answer (`WAITS_FOR_ANSWER`), is a 400. A fund with no shares registered for the year is read on the year before's, named in `fundSharesFrom` | `compute/controller/DraftComputationController.java`; `compute/SaleWhatIfService.java` |
| `POST /api/v1/me/tax/drafts/{draftId}/units-before-tax` | `@Valid UnitsBeforeTaxRequest` (`stockCode`, `brokerName`, `exchangeName`, `price`, `soldOn`, today when left out) → `UnitsBeforeTax`: the most units one sale can take before the year's bill rises by ₹10 or more, that sale, and the sale of every unit (W-959). Every unit is tried once, smaller sales are worked out from its lots, and the quantity found is tried itself; nothing is kept | `compute/controller/DraftComputationController.java`; `compute/UnitsBeforeTaxService.java`; `compute/GainsInPart.java` |
| `POST /api/v1/me/tax/drafts/{draftId}/loss-sales` | `@Valid LossSalesRequest` (`holdings`, 1 to 20, each with `price` and `quantity`, every unit when left out; `soldOn`) → `LossSales`: each holding sold by itself, its loss set off and left over, and whether it `CUTS_TAX`, `MEETS_UNTAXED_GAINS`, is `LEFT_OVER` or is `NO_LOSS`; then all of them together (W-960). Nothing is kept | `compute/controller/DraftComputationController.java`; `compute/LossSalesService.java` |
| `POST /api/v1/me/tax/drafts/{draftId}/sale-across-years` | `@Valid SaleAcrossYearsRequest` (`stockCode`, `brokerName`, `exchangeName`, `quantity`, `price`, `soldOn`, today when left out, `soldNextYearOn`, the next year's first day when left out) → `SaleAcrossYears`: the same sale made in either year, both years' tax for each, the money left over both and what waiting saves (W-965). A next year with no law yet is worked out on this year's and marked `nextYearEstimated` (W-963). Nothing is kept | `compute/controller/DraftComputationController.java`; `compute/SaleAcrossYearsService.java`; `tax/engine/api/NextYear.java` |
| `GET /api/v1/me/tax/drafts/{draftId}/losses-to-carry` | → `LossesToCarry`: the capital losses the year leaves, by the year each arose and by term, with the last year each can be used (W-964) | `compute/controller/DraftComputationController.java`; `compute/LossesToCarryService.java` |
| `POST /api/v1/me/tax/drafts/{draftId}/what-if-across-years` | `If-Match`, `@Valid DraftWhatIfAcrossYearsRequest` (`change`; `nextYear`, what differs next year either way; `changeNextYear`, what the change is then; each a patch) → `DraftWhatIfAcrossYears`: both years before and after, and what the change does to each year's bill and to both (W-966). 409 where the draft has moved on. Nothing is kept | `compute/controller/DraftComputationController.java`; `compute/DraftWhatIfAcrossYearsService.java` |
| `POST /api/v1/me/tax/families/year` | `@Valid FamilyYearRequest` (`drafts`, 2 to 6, one for each person; `everyAdultAgrees`, which must be true) → `FamilyYear`: each person's bill, untaxed gains left, losses to carry, deduction room and sales of gifted shares with whose income each is, and the bills added up (W-967, W-968). Each person's `incomeOfOthers` lists the relation, child’s name where applicable, amount before tax and optional advice (`says`). For children matched by name and birth date, the view compares the parents’ total incomes without that child’s entries. It names the higher-income parent if the entry belongs on their draft, warns if both counted it and gives no recommendation on a tie. It checks the child’s age on receipt. It does not check which parent counted the income in an earlier year. 400 where two drafts are one person's or of different years, or one is a Hindu undivided family's. Nothing is kept | `compute/controller/FamilyYearController.java`; `compute/FamilyYearService.java` |
| `POST /api/v1/me/tax/families/plan` | `@Valid FamilyPlanRequest` takes the same 2 to 6 drafts and adult agreement as the family year, plus optional `sales` (2 to 6 distinct selected drafts, each with `draftId` and a `SaleWhatIfRequest` in `sale`). `FamilyPlan` compares a common payment by cheapest family bill and the entered sales by tax and charges per rupee sold. Parents’ cover compares only people listing the same living parent, once for the parents they share. A refused sale appears last with its reason. A lead below ₹10 on the comparable amount gives no best. Nothing is kept (W-969) | `compute/controller/FamilyYearController.java` and `compute/FamilyPlanService.java` |
| `POST /api/v1/me/tax/drafts/{draftId}/compare-elections` | → `DraftElectionComparison`: the regime, the houses and the set-off order priced together (W-394; read-only, nothing stored); each priced choice names its houses by the draft's id and the user's own `name` for the house, an optional field of `/entered/houseProperties/{n}` that the engine never sees (W-803) | `compute/controller/DraftComputationController.java:89` – `:92`; `compute/DraftComputationService.java:154` – `:163` |
| `GET /api/v1/me/tax/drafts/{draftId}/forecast` | → `DraftForecast` (read-only, nothing stored); `bill`, `interest` and `fees` add up to `liability` (W-764), and each driver has a `plainName` (W-765) | `compute/controller/DraftComputationController.java:87` – `:90`; `compute/DraftForecastService.java:43` – `:52` |
| `GET /api/v1/me/tax/drafts/{draftId}/reconciliation` | → `DraftReconciliation` (behind `app.tax.documents.enabled`; logs `DOCUMENT` read per confirmed certificate) | `compute/controller/DraftComputationController.java:92` – `:95`; `compute/DraftReconciliationService.java:65` – `:88` |
| `GET /api/v1/me/tax/drafts/{draftId}/calendar` | → `DraftCalendar` (read-only, nothing stored); each entry has a `plainName` beside its rule (W-765), and a change of regime its parts in `regimeChange` (`movesTo`, `withdraws`, `withdrawsName`, `form`; W-900) | `compute/controller/DraftComputationController.java:97` – `:100`; `compute/DraftCalendarService.java:48` – `:58` |
| `GET /api/v1/me/tax/drafts/{draftId}/plan` | → `DraftPlan`: every step still open, each priced alone in every regime (W-940), the best set with no money put aside and the best with (W-941), the advance tax still to pay, what to check first, and what it took as none (`assumed`, W-943); read-only, nothing stored | `compute/controller/DraftComputationController.java`; `compute/DraftPlanService.java`; `engine/optimise/YearPlanning.java` |
| `GET /api/v1/me/tax/drafts/{draftId}/plan/question` | → `DraftPlanQuestion`: the one missing fact that could change the plan most, with the tax at stake and the money put aside for nothing; else the next unanswered part, and why nothing is asked (W-942); read-only, nothing stored | `compute/controller/DraftComputationController.java`; `compute/DraftPlanQuestionService.java`; `engine/optimise/FactWeighing.java` |
| `PUT /api/v1/me/tax/drafts/{draftId}/plan/decisions` | `PlanDecisionRequest` (`kind`, `code`, `decision`: `DONE`, `TURNED_DOWN` or `LATER`) → `DraftPlan` with `decisions`; a step turned down is left out of the best sets; the first decision keeps the plan followed (W-944) | `compute/controller/DraftComputationController.java`; `compute/PlanFollowingService.java` |
| `DELETE /api/v1/me/tax/drafts/{draftId}/plan/decisions/{decisionId}` | → `DraftPlan` without the decision (W-944) | `compute/controller/DraftComputationController.java`; `compute/PlanFollowingService.java` |
| `PUT /api/v1/me/tax/drafts/{draftId}/plan/followed` | keeps the plan as it is now, in place of any before → `DraftPlanChanges` (W-945) | `compute/controller/DraftComputationController.java`; `compute/PlanFollowingService.java` |
| `GET /api/v1/me/tax/drafts/{draftId}/plan/changes` | → `DraftPlanChanges`: the plan followed against today's, and what each cause did by itself (W-945); read-only, nothing stored | `compute/controller/DraftComputationController.java`; `compute/DraftPlanChangesService.java` |
| `GET /api/v1/me/tax/drafts/{draftId}/completeness` | → `DraftCompleteness` (top 5 surfaced + rest, each with the rule's `plainName`, W-813; read-only) | `compute/controller/DraftComputationController.java:102` – `:105`; `compute/DraftCompletenessService.java:48` – `:59` |
| `GET /api/v1/me/tax/drafts/{draftId}/onboarding` | → `DraftOnboarding` (5 steps in order + `next`; read-only) | `compute/controller/DraftComputationController.java:107` – `:110`; `compute/DraftOnboardingService.java:49` – `:57` |
| `GET /api/v1/me/tax/drafts/{draftId}/claims` | → `DraftClaims` (`claimed` priced + `notClaimed`; read-only); each claim lists the `regimes` it may be made in, `inPart` where only some of it (W-766) | `compute/controller/DraftComputationController.java:112` – `:115`; `compute/DraftClaimsService.java:50` – `:60` |
| `GET /api/v1/me/tax/drafts/{draftId}/claim-integrity` | → `DraftClaimIntegrity` (per-rule allowed vs evidenced, each with the rule's `plainName`, W-813, and beside `says` its `standing`, the `missing` proof by kind and the `unsupportedTenancies`, W-847; read-only); each of `unsupportedTenancies` gives its `location` (W-931) | `compute/controller/DraftComputationController.java:117` – `:120`; `compute/DraftClaimIntegrityService.java:58` – `:67` |
| `GET /api/v1/me/tax/drafts/{draftId}/document-checklist` | → `DraftDocumentChecklist` (per claimed playbook's required documents, a landlord's or lender's missing particulars with the `unsupportedTenancies` and `unsupportedLoans`, W-876; read-only); each of `unsupportedTenancies` gives its `location` and each of `unsupportedLoans` its `houseName`, where one was entered (W-931) | `compute/controller/DraftComputationController.java:122` – `:125`; `compute/DraftDocumentChecklistService.java:57` – `:69` |
| `POST /api/v1/me/tax/drafts/{draftId}/itr-form` | `ItrFormRequest` (`regime`, `returnKind`) → `DraftItrForm` (read-only). Alongside the form choice, `incomeOfOthers` lists relation, child member ID, head, amount and the child’s or sole spouse’s name where known. `notFilled` flags missing names, a chosen form without SPI when entries exist, and sales of gifted shares counted for this giver but missing from the list. | `compute/controller/DraftComputationController.java`, `compute/DraftItrForm.java` |
| `POST /api/v1/me/tax/drafts/{draftId}/optimise` | `@Valid DraftOptimisationRequest` → `DraftOptimisation` (engine `Optimisation` + `hrSupport`; `names`, what a page calls each amount in it, by code, W-818; read-only); a change that cannot be tried is a 400 with `refusal` (`PayChangeRefusal`, W-851) | `compute/controller/DraftComputationController.java:133` – `:137`; `compute/DraftComputationService.java:177` – `:186` |
| `GET /api/v1/me/tax/profiles/{profileId}/capital-gains/{taxYear}` | `?asOf=yyyy-MM-dd` (optional) → `CapitalGainsView` (portfolio holder only; read-only); `realised` has a row for each sale and purchase it took from, with `stockCode`, `stockName`, `quantity`, `saleValue` and `cost` as recorded (`compute/RealisedSale.java`, W-762), while a tax reads the sales grouped; a sale in `salesWithoutFacts` has a `reason`, its `saleTransactionId` (W-815) and the `stockName` the sale recorded (W-914), a held lot without a term a `refusalReason` (W-816); each held lot gives its `broker`, `accountHolder`, `stockName` and `instrumentKind` (W-925) | `compute/controller/DraftComputationController.java:139` – `:143`; `compute/CapitalGainsViewService.java:35` – `:49` |
| `GET /api/v1/me/tax/computations/{receipt}` | → `DraftComputationView` (logs `COMPUTATION` read) | `compute/controller/DraftComputationController.java:145` – `:148`; `compute/DraftComputationService.java:220` – `:226` |
| `GET /api/v1/me/tax/profiles/{profileId}/computations` | `Pageable` → `PagedModel<ComputationListing>` (newest `computedAt` first, tie by `receipt`; each row with its `bill` and `finalAmount`, W-744; logs `COMPUTATION` read per listed row) | `compute/controller/DraftComputationController.java:151` – `:154`; `compute/DraftComputationService.java:199` – `:213` |
| `GET /api/v1/me/tax/computations/{receipt}/report` | → `application/pdf` (`attachment; filename="<receipt>.pdf"`, generated on request, kept nowhere) | `compute/controller/DraftComputationController.java:157` – `:162`; `compute/ComputationReportService.java:51` – `:58` |
| `GET /api/v1/me/tax/profiles/{profileId}/held-assets` | `?asOf=yyyy-MM-dd` (optional, default today), `?term=SHORT_TERM\|LONG_TERM` (optional) → `HeldAssetsView`; a lot or route with a `note` has a `noteReason` (W-816); each lot and total has its `stockName` and `instrumentKind` (W-917) | `compute/controller/HeldAssetsController.java:35` – `:40`; `compute/HeldAssetsViewService.java:46` – `:57` |
| `GET /api/v1/me/tax/profiles/{profileId}/held-assets/excel` | same params → `.xlsx` (`attachment; filename=held-assets-<asOf>.xlsx`, sheets `LOTS` and `TOTALS`) | `compute/controller/HeldAssetsController.java:42` – `:50`; `compute/HeldAssetsWorkbook.java:15` – `:42` |

### Documents (`documents/controller/`)

All five answer **503** `"Uploading documents is switched off (app.tax.documents.enabled=false)"` while `app.tax.documents.enabled` is `false`, which every profile ships (`application.yaml`; `documents/DocumentSwitch.java:12` – `:21`; §6).

| Method and path | Body / params → answer | Where |
|---|---|---|
| `POST /api/v1/me/tax/documents` | multipart `file`, `profileId`, `taxYear` (`int`, the start year), `documentType` (`DocumentType`) → `DocumentView(documentId, profileId, taxYear "2026-27", documentType, pages, uploadedAt, newlyStored)`; the same bytes under the same profile answer the stored document with `newlyStored = false` | `documents/controller/DocumentController.java:32` – `:36`; `documents/DocumentService.java:69` – `:95`; `documents/DocumentView.java:15` – `:22` |
| `GET /api/v1/me/tax/documents?profileId=&taxYear=` | → `PagedModel<UploadedDocumentResponse>`, the latest upload first: what each is, how its latest reading ended and whether that is confirmed (W-742) | `documents/UploadedDocuments.java` |
| `DELETE /api/v1/me/tax/documents/{documentId}` | deletes the file, its readings and any confirmation (W-742); a reading that ends after it is not kept (`jobs/ParseDocuments.java`) | `documents/UploadedDocuments.java` |
| `GET /api/v1/me/tax/documents/{documentId}/parse` | → `ParseView(documentId, state WAITING / READ, reading, employeePan MATCHES / DIFFERS / NOT_READ, confirmed)`; `reading` is the latest attempt's `(attemptId, outcome, fields, unmappedText, notes)`; records a `DOCUMENT` read | `documents/controller/DocumentController.java:38` – `:41`; `documents/DocumentService.java:97` – `:102`, `:129` – `:139`; `documents/ParseView.java:16` – `:60` |
| `POST /api/v1/me/tax/documents/{documentId}/confirm` | `@Valid ConfirmationRequest(attemptId, accepted, corrected, rejected)` (a list or map left out is empty) → `ParseView` with `confirmed = true` | `documents/controller/DocumentController.java:43` – `:46`; `documents/DocumentService.java:104` – `:127`; `documents/ConfirmationRequest.java:12` – `:18` |

### Erasure, jobs and the Gazette watch (`erasure/controller/`, `controller/`)

The erasure route is in the `me` zone. The other three are in the `admin` zone (`@AdminApi`, prefix `/api/v1/admin/tax`) and also carry `@PreAuthorize("hasRole('SUPER_USER')")`.

| Method and path | Body / params → answer | Where |
|---|---|---|
| `POST /api/v1/me/tax/profiles/{profileId}/erasure` | → **202** `ErasureReceipt(profileId, requestedAt, eraseOn, erased, heldUntilThen, erasedAt, contact)`; the profile is held at once and erased by the retention purge once `app.privacy.erasure-hold` has passed | `erasure/controller/ErasureController.java:27` – `:31`; `erasure/ErasureService.java:30` – `:40`; `erasure/ErasureReceipt.java:12` – `:26` |
| `GET /api/v1/me/tax/profile-erasures` | → the receipt of each profile the caller asked to erase, latest first; `erasedAt` once done; kept a year after that (W-756) | `erasure/controller/ErasureController.java`; `erasure/ErasureService.java` |
| `GET /api/v1/admin/tax/gazette-leads` | `Pageable` → `PagedModel<GazetteLeadResponse>`, newest `foundAt` first, the id breaking a tie | `controller/GazetteWatchController.java:29` – `:33`; `gazette/GazetteWatchService.java:30` – `:33` |
| `GET /api/v1/admin/tax/gazette-cursor` | → `GazetteCursorResponse`; 204 until somebody has set it (W-809) | `controller/GazetteWatchController.java`; `gazette/GazetteWatchService.java` |
| `PUT /api/v1/admin/tax/gazette-cursor` | `@Valid GazetteCursorRequest(year, lastNumber)` → `GazetteCursorResponse` (the cursor, `updatedBy` = the caller) | `controller/GazetteWatchController.java:36` – `:40`; `gazette/GazetteWatchService.java:41` – `:58` |
| `GET /api/v1/admin/tax/jobs` | → list of `TaxJobListing(name, canRun)`, by name; `canRun = false` for the Gazette watch while its switch is off (W-852) | `controller/TaxJobController.java:33`; `jobs/TaxJobDirectory.java:26` |
| `POST /api/v1/admin/tax/jobs/{name}/run` | → `JobRunReceipt(job, ran)`; `ran = false` when another run holds the job's lease | `controller/TaxJobController.java:39`; `jobs/TaxJobDirectory.java:35`; `jobs/JobRunReceipt.java:9` |

### Refusals (all parts)

Every `BadRequestException` and `IllegalArgumentException` maps to HTTP **400** (`ProblemDetail`, `shared/exception/ControllerAdviser`). `DraftConflictException` is caught by `DraftController` / `SalaryImportController` and answered as HTTP **409** with a `DraftConflict(message, current, conflictingPaths)` body and the current `ETag` (`workspace/controller/DraftController.java:77` – `:79`, `:103` – `:105`; `workspace/controller/SalaryImportController.java:44` – `:46`).

| When | Status & message | Where |
|---|---|---|
| Profile absent, belongs to another account, or held for erasure | 400 `"This account holds no such profile"`, with `refusal.reason` `NO_SUCH_PROFILE`, the same for each (W-898) | `profile/TaxProfileService.java:56` – `:61` |
| Second active profile of the account names the same `accountHolderId` | 400 `"Another profile of this account already names this account holder"` | `profile/TaxProfileService.java:26`, `:114` (W-485, W-505b) |
| Duplicate PAN (`pan_digest` unique index) | 400 `"A profile already holds the PAN <masked>"` | `profile/TaxProfileService.java:94` – `:96` |
| Missing/blank name or bank name | 400 `"A name is required"` | `profile/ProfileFacts.java:11` – `:15` |
| Malformed or null PAN (required on profile; validated when non-null on family/employer/landlord/lender) | 400 `"A PAN is five capital letters, four digits and a capital letter"` | `profile/Pan.java:11` – `:17`; `profile/ProfileFacts.java:17` – `:21` |
| Missing/blank employer TAN | 400 `"An employer needs its TAN"` | `profile/Tan.java:9` – `:13` |
| Missing required enum/date on profile or reference requests | 400 `"A profile needs a kind"` / `"A profile needs a residential status"` / `"An individual needs a date of birth"` / `"A family member needs a relationship"` / `"A family member needs a date of birth"` / `"An employer needs a type"` / `"A lender needs a kind"` / `"A bank account needs a kind"` | `profile/TaxpayerProfileRequest.java:14` – `:18`; `FamilyMemberRequest.java:16` – `:17`; `EmployerRequest.java:13`; `LenderRequest.java:10`; `BankAccountRequest.java:9` |
| Reference record absent or belongs to another profile | 400 `"This profile holds no such record"`, with `refusal.reason` `NO_SUCH_RECORD` (W-898) | `profile/TaxProfileReferenceService.java:152` – `:154` |
| Duplicate TAN on the same profile (`tax_employers_tan_idx` only, W-395d; any other integrity failure is a 500) | 400 `"This profile already holds an employer with that TAN"` | `profile/TaxProfileReferenceService.java:161` – `:163` |
| Draft absent (or its profile not owned / held for erasure) | 400 `"This account holds no such draft"` (or profile message), with `refusal.reason` `NO_SUCH_DRAFT` for each, another account's draft included (W-894) | `workspace/DraftService.java:313` – `:318` |
| `copyOf` names a draft of another profile or tax year (W-763) | 400 `"A draft can be copied only within its own profile and tax year"` | `workspace/DraftService.java` (`copyDraft`) |
| Trades wait for the owner's answer while the gains or held assets are read (W-767) | 400 with `refusal`: `reason` `TRADES_WAITING`, `waitingTrades` | `portfolio/trade/service/HeldTradeService.java` (`requireNoneOpen`) |
| A PAN on file, an account holder another profile names, or an employer's TAN entered twice (W-821) | 400 with `refusal.reason` `PAN_ON_FILE`, `HOLDER_TAKEN` or `EMPLOYER_ON_FILE` | `profile/ProfileRefusal.java` |
| A field of a taxpayer, family member, employer, landlord, lender or bank account is missing or wrong (W-889) | 400 with `refusal`: `reason` `FIELD_MISSING`, `PAN_NOT_VALID`, `PAN_SENT_WITH_REMOVAL` or `ACCOUNT_NUMBER_NOT_MASKED`, and the `field`; never what was sent | `profile/ProfileFacts.java`, `profile/Pan.java`, `profile/Tan.java`, `profile/BankAccountRequest.java` |
| An employer's estimate or projection names an employment the draft does not hold, or an estimate a day outside the tax year (W-899) | 400 with `refusal`: `reason` `NO_SUCH_EMPLOYMENT`, or `DAY_OUTSIDE_TAX_YEAR` with `firstDay` and `lastDay` | `compute/EstimateRefusal.java` |
| A first figure or its preview lacks a field, or the pay is nil (W-889) | 400 with `refusal`: `reason` `FIELD_MISSING` or `PAY_NOT_ABOVE_NIL`, and the `field` | `compute/FirstFigureRefusal.java` |
| Missing/blank draft label | 400 `"A draft needs a label"`, with `refusal.reason` `LABEL_MISSING` (W-894); one past 200 characters is refused too (W-909) | `workspace/DraftService.java:102` – `:104` |
| The year's workspace is asked for before anything was started in it | 400 `"This profile has no workspace for that year"`, with `refusal.reason` `YEAR_NOT_STARTED` (W-894) | `workspace/DraftService.java` (`workspace`) |
| Missing or malformed `If-Match` header (must match `^"rev-(\d{1,9})"$`) | 400 `"A change needs an If-Match header holding the revision it was made against"`; `REVISION_MISSING` in `refusal.reason` (W-955) | `workspace/controller/DraftController.java:40`, `:115` – `:121` |
| Patch not a JSON array, unsupported op (not `add`/`remove`/`replace`), missing `value`, empty path, missing parent/target, bad array index, or path not starting with `/` | 400 `"A patch is an array of operations"` / `"A patch may add, remove or replace, but it asked to …"` / `"A patch's <op> needs a value"` / `"A patch needs a path below the document's root"` / `"A patch's target <k> does not exist"` / `"A patch's path passes through a value at <k>"` / `"A patch's path does not exist at <k>"` / `"A patch's array position is out of range at <k>"` / `"A patch's path starts with /"` | `workspace/JsonPatchApplier.java:21` – `:100` |
| Patched inputs fail strict binding to `DraftInputs` | 400 `"The draft's inputs do not fit at /<path>"` (never echoes values), with `refusal`: `at` the path and `reason` `FIELD_NOT_KNOWN`, `VALUE_NOT_READ` or `ENTRY_BREAKS_A_RULE`, or the entry's own reason (W-864) | `workspace/DraftInputsMapper.java` (`requireBinds`); `workspace/DraftEntryRefusal.java` |
| An employer's year does not fit: its days, payslips, raises or what the employer was told | 400 with `refusal`: `reason`, `at`, and `firstDay` and `lastDay` where a day is the problem; both are absent where no day fits (W-865) | `workspace/EmployerYear.java`; `workspace/DraftEntryRefusal.java` |
| An entry names a job, tenancy, house, loan, landlord or lender the draft does not hold, or names one by place, or its id is blank or repeated | 400 with `refusal`: `reason` `NOT_ENTERED`, `NAMED_BY_PLACE`, `VALUE_MISSING` or `ID_REPEATED`, and `at` (W-866) | `workspace/DraftEntryIds.java`; `workspace/DraftInputs.java` (`ThirdParties`) |
| Newly added landlord/lender id not held by this profile | 400 `"landlord <id> is not one of this profile's landlords"` / `"lender <id> is not one of this profile's lenders"`, with `refusal.reason` `LANDLORD_NOT_ON_FILE` or `LENDER_NOT_ON_FILE` (W-866) | `profile/TaxProfileReferenceService.java:110` – `:123`; `workspace/DraftService.java:200` – `:210` |
| Evidence does not match entries by position, exceeds tenancy months / incurred amount / paid total, or names an unentered code / absent Agniveer fund | 400 naming the `/evidence/...` path, never an amount, with `refusal`: `reason` `PROOF_BEYOND_CLAIM`, `NEGATIVE`, `PROOF_NOT_MATCHED` or `NOT_ENTERED`, `at`, and `mostMonths` or `mostAmount` (W-866) | `workspace/EvidenceHeld.java`; `workspace/ChapterViiiEvidence.java` |
| A health payment, disabled dependant, specified-disease treatment or leave-travel traveller names a family member by position, or by an id not in the profile's family (W-503); a draft stored before names them by position and is read with the ids of the members at those positions, in the order added | 400 naming the path, and `GET …/profiles/{profileId}/family-members` for the ids; `refusal.reason` `NAMED_BY_PLACE` or `NOT_IN_PROFILE`, and `at` (W-866) | `workspace/FamilyLinks.java` |
| `/filing/ofWhichByEmployer` negative or exceeds `/filing/taxAtSource` | 400 (`IllegalArgumentException` inside `DraftInputs.Filing`; caught as bind refusal on patch) | `workspace/DraftInputs.java:92` – `:96` |
| `/filing/declarations` names a question not asked for the year or wrong answer kind | 400 (from `TaxLaw.requireAsked`) | `workspace/DraftService.java:204` – `:205` |
| Illegal draft status transition or null status | 400 `"A draft that is <current> cannot become <next>"`; a status left out is `STATUS_MISSING`, and a regime sent with any status but `ACTED_ON` is `REGIME_BEFORE_ACTING`, in `refusal.reason` (W-894) | `workspace/DraftService.java:245` – `:247` |
| Requested revision number does not exist (negative or above `currentRevision`) | 400 `"This draft has no revision <number>"`, with `refusal`: `reason` `REVISION_NOT_THERE` and the latest `revision` (W-867) | `workspace/DraftService.java` (`inputsAt`); `workspace/DraftRefusal.java` |
| A draft copied from another year or profile, or a regime the year does not offer or a late return can no longer choose | 400 with `refusal.reason` `COPY_FROM_ELSEWHERE`, `REGIME_NOT_OFFERED` with `regimesOffered`, or `REGIME_CHOSEN_TOO_LATE` (W-867) | `workspace/DraftRefusal.java` |
| Patch/import against non-editable draft (`ACTED_ON` or `ARCHIVED`) | **409** `"A draft that is <status> cannot be edited"` (`conflictingPaths = []`) | `workspace/DraftService.java:172` – `:175` |
| Patch/import against stale `If-Match` revision | **409** `"This draft has moved on to revision <N>"` + overlapping paths | `workspace/DraftService.java:176` – `:178`, `:290` – `:300` |
| Concurrent save collided on all 5 retries | **409** `"Another save of this draft had not finished; read the draft and send again"` (`conflictingPaths = []`) | `workspace/DraftSaveRetry.java:65` – `:67`; `workspace/DraftService.java:285` – `:288` |
| Salary workbook empty, > 1,048,576 bytes, child process failure, unreadable workbook (no sheet, empty first sheet, missing `Component` or both amount headers, > 200 rows), or invalid rupee cell | 400 `"The workbook is empty"` / `"A salary workbook is at most 1048576 bytes"` / `"The workbook could not be read: …"` / child's `reason` / `"Row <n>: the <annual\|monthly> amount is not a rupee figure"` | `workspace/importing/SalaryImportService.java:66` – `:71`, `:175` – `:192`, `:206` – `:212`; `SalaryStructureWorkbook.java:50` – `:67`, `:84` – `:86` |
| Salary import apply: missing `employment`, row decided twice / stray / undecided, unknown component code, mapped row has no amount, duplicate component across rows, every row left out, `employment` already has `components`, or workbook SHA-256 already imported into this draft | 400 naming the offending rows/code/earlier revision | `workspace/importing/SalaryImportDecisions.java:19` – `:21`; `SalaryImportService.java:119` – `:132`, `:146` – `:169`; `workspace/DraftService.java:164` – `:166` |
| Compute with missing/blank `regime` | 400 `"A computation needs a regime"`, with `refusal.reason` `REGIME_MISSING` (W-894) | `compute/DraftComputationService.java:85` – `:87` |
| Compute / view on a draft with no `/filing/dueDate` | 400 `"A computation needs the draft's /filing/dueDate"` | `workspace/DraftInputs.java:106` – `:108`; `assemble/EngineInputsAssembler.java:66` |
| First figure missing label, non-positive `grossPay`, or missing `dueDate` | 400 `"A first figure needs /label, the draft's label"` / `"… /grossPay, the year's gross pay, above nil"` / `"… /dueDate, the day the return is due"` | `compute/DraftFirstFigureService.java:54` – `:64` |
| Choose ITR form missing `regime` or `returnKind` | 400 `"A form choice needs a regime, since total income depends on it"` / `"A form choice needs a returnKind, …"`; a missing regime has `refusal.reason` `REGIME_MISSING` (W-894) | `compute/DraftComputationService.java:157` – `:163` |
| Optimise missing `movable`, `residual` or `cashFloor`; unknown fund in `movableFunds`; non-numeric `cashFloor`; `verificationBreadth` above `app.tax.optimiser.exhaustive-breadth` | 400 `"An optimisation needs movable, residual and cashFloor"` / `"movableFunds names no fund …"` / `"cashFloor must be an amount in rupees …"` / `"The exhaustive check can cover at most <N> components here, not <asked>"` | `compute/DraftOptimisationRequest.java:35` – `:37`, `:71` – `:75`, `:86` – `:92`; `compute/OptimiserSettings.java:29` – `:36` |
| Capital-gains or held-assets view on a profile naming no `accountHolderId` | 400 `"This profile names no account holder; name one of GET /api/v1/me/portfolio/account-holders"`, with `refusal.reason` `TAKES_NO_TRADES` (W-817) | `compute/CapitalGainsViewService.java:40`; `compute/HeldAssetsViewService.java:46`, `:68` |
| Reconciliation when `app.tax.documents.enabled=false`, or when no comparable certificate for the draft's year is confirmed | **503** (from `DocumentSwitch.requireEnabled`); 400 `"No certificate of this draft's tax year is confirmed yet: confirm one to reconcile it"`, with `refusal.reason` `NO_PAPER_CONFIRMED` (W-894) | `compute/DraftReconciliationService.java:66`, `:76` – `:78` |
| Receipt absent, belongs to another account, or its draft/profile is held for erasure | 400 `"This account holds no such receipt"`, with `refusal.reason` `NO_SUCH_COMPUTATION` (W-898); `NO_SUCH_DRAFT` where its draft or profile is held | `compute/DraftComputationService.java:220` – `:224` |
| Portfolio amount is NaN, infinite, or has > 2 decimal places (`MoneyBridge.fromTMoney`) | 400 `"A portfolio amount was …"` / `"A portfolio amount of … is not canonical to paise …"` | `portfolio/MoneyBridge.java:26` – `:37` |
| Documents switched off | **503** `"Uploading documents is switched off (app.tax.documents.enabled=false)"` | `documents/DocumentSwitch.java:12`, `:17` – `:21` |
| Upload of a form no parser reads (`FORM_16`, `FORM_122`, `FORM_123`), or a year whose pack has no layout of the form | 400 `"No parser reads <type>"` / `"<type> has no layout for tax year <label>"`, with `refusal.reason` `TYPE_NOT_READ` or `YEAR_NOT_READ` (W-892) | `documents/DocumentService.java:73` – `:76` |
| Upload larger than `max-bytes`; malware found; not starting `%PDF-`; password-protected; unopenable; no pages; more than `max-pages` | 400 `"A document is at most 20971520 bytes"` / `"This file failed the malware scan and was not stored"` / `"Only a PDF can be uploaded"` / `"The PDF is protected by a password: upload it without one (a password is never kept)"` / `"The PDF cannot be opened: <reason>"` / `"The PDF has no pages"` / `"A document has at most 50 pages"`, with `refusal` (`UploadRefusal`, W-892): `reason` `TOO_LARGE` with `mostBytes`, `MALWARE_FOUND`, `NOT_A_PDF`, `PASSWORD_PROTECTED`, `NOT_READABLE`, `NO_PAGES` or `TOO_MANY_PAGES` with `mostPages`. An empty file is `EMPTY`; a text file that is a PDF, holds a NUL byte or is no UTF-8 is `NOT_TEXT` | `documents/store/DocumentBytes.java:43` – `:50`, `:86` – `:101`; `documents/store/MalwareScan.java:49` – `:53` |
| The scanner unreachable, slow, or answering neither clean nor infected; the GridFS store unreachable | **503** `"The malware scan could not be completed; nothing was stored"` / `"The document store cannot be reached; try again later"` | `documents/store/MalwareScan.java:54` – `:55`, `:73` – `:76`, `:90` – `:92`; `documents/store/DocumentBytes.java:104` – `:110` |
| Document absent, of another account, or of a held profile | 400 `"This account holds no such document"`, with `refusal.reason` `NO_SUCH_DOCUMENT` (the same for each, W-898) | `documents/DocumentService.java:54`, `:141` – `:149` |
| Confirming an attempt that is not the latest (or no `attemptId`); a `FAILED` reading; one already confirmed | 400 `"Only the latest reading of this document can be confirmed"` / `"A reading that failed has nothing to confirm"` / `"This reading is already confirmed"`, with `refusal.reason` `NOT_THE_LATEST_READING`, `READING_FAILED` or `ALREADY_CONFIRMED` (`ConfirmationRefusal`, W-893); a missing `attemptId` keeps its sentence alone | `documents/DocumentService.java:108` – `:115` |
| Accepting a row not read; a row both accepted and corrected; rejecting a row not read; correcting a path that is no single-value row of the layout; a path both accepted and rejected | 400 `"<path> was not read, so it cannot be accepted: correct it instead"` / `"<path> is both accepted and corrected"` / `"<path> was not read, so it cannot be rejected"` / `"<path> is not a row of FORM_130 that can be written"` / `"A field is accepted or rejected, not both: <path>"`; all but the last have `refusal` with the `line` and the `reason` `LINE_NOT_READ`, `ACCEPTED_AND_CORRECTED` or `LINE_NOT_WRITABLE` (W-893) | `documents/ConfirmedRows.java:28` – `:43`, `:47` – `:55`; `documents/ingest/DocumentConfirmation.java:24` – `:28` |
| A correction that does not read as its row's kind | 400 `"<path>: '<text>' is not an amount in rupees, e.g. 950000 or 950000.50"` / `"… is not yes or no"` / `"… is not a period as yyyy-MM-dd/yyyy-MM-dd"`, with `refusal`: the `line` and `reason` `NOT_AN_AMOUNT`, `NOT_YES_OR_NO` or `NOT_A_PERIOD` (W-893) | `documents/Corrections.java:29` – `:60` |
| Erasure of a profile absent, of another account, or already held | 400 `"This account holds no such profile"` (`TaxProfileService.owned`) | `profile/TaxProfileService.java:71` – `:72` |
| A job name no job has; the Gazette watch while `app.tax.gazette-watch.enabled` is false | 400 `"No tax job is named <name>; the jobs are [account-erasure, auto-archive, gazette-watch, log-retention, parse-documents, retention-purge, staleness-sweep]"` / `"The Gazette watch is off (app.tax.gazette-watch.enabled); runbook §3.6 in tag docs-history-m5 turns it on"` | `jobs/TaxJobDirectory.java:29` – `:34` |
| Cursor year before 2009 or after this year; `lastNumber` not positive | 400 `"The year must be a Gazette folder from 2009 to <this year>, but was <year>"` / `"The last number read must be positive, but was <n>"` | `gazette/GazetteWatchService.java:21`, `:42` – `:49` |
| A user's token on an admin route | 403 | `controller/GazetteWatchController.java:30`, `:37`; `controller/TaxJobController.java:22` |
| The confirmed employee PAN is another than the profile's, or is not among the confirmed rows | 400 `"This document is for another PAN than the profile's"` / `"The document's PAN (<its label>) is not read: correct it to confirm"`, with `refusal`: the PAN's `line` and `reason` `PAN_OF_ANOTHER` or `PAN_NOT_READ` (W-893) | `documents/DocumentService.java:118` – `:122` |

## 4. Stored data

PostgreSQL tables (W-337b, D-939/D-940 laid out 17 of the 20 as a dormant baseline; W-337f, D-951 built the entities,
added the 3 the baseline deferred, and replaced the GridFS bucket; `db/migration/taxplanning/V5__taxplanning.sql`
and `V10__taxplanning.sql`). Primary keys are caller-assigned `VARCHAR(255)`: 15 of the 20 entities implement
`CreatedWithId` (a caller sets the id and a transient `newlyCreated` flag before the first save, same idiom as
every other `CreatedWithId` entity app-wide); the other 5 (`ProfileErasure`, `GazetteLead`, `JobFailure`,
`JobLease`'s business key, `AccessRecord`) get a `@PrePersist`-assigned UUID if the caller leaves the id absent.
Every one of the 20 embeds `AuditColumns` (`created_by`, `updated_by`, `created_at`, `updated_at`) - 5 had no audit
trail at all under Mongo and gained it fresh in V10 (`tax_gazette_cursor`, `tax_gazette_leads`, `tax_access_log`,
`tax_job_failures`, `tax_job_leases`); `tax_gazette_cursor`'s pre-existing manual `updated_at`/`updated_by` columns
were folded into the same embeddable instead of being set by hand.

**Encrypted fields** (`EncryptedColumn` for text, same as every other module since W-337a) carry over field for
field from the Mongo-era `EncryptedField`, with one exception this port found: `FamilyMember.dateOfBirth` and
`TaxpayerProfile.dateOfBirth` (`LocalDate`) and both entities' `disability` (`DisabilitySeverity`) were encrypted
non-string fields - a shape no other module had yet. `EncryptedColumn` stays scoped to text; two new converters
cover it instead: `shared.protection.EncryptedDateColumn` (generic, any module) and
`tax.planning.profile.EncryptedDisabilitySeverityColumn` (lives in `tax.planning`, not `shared`, because `shared`'s
allowed dependencies are `portfolio` only and this converter must import a `tax.engine` type). V5's baseline DDL
declared `date_of_birth` as a real `DATE` column, not knowing it would hold ciphertext; V10 corrects the column
type to `TEXT` on both tables.

**Opaque, never-queried-into fields** are `TEXT` JSON columns via `shared.entity.JsonColumnConverter`: `DraftComputation.ruleChecksums`
(`Map<String,String>`, a new `compute.StringMapConverter`), `DraftRevision.importedFrom` (`WorkbookImport`) and
`FilingDraft.staleness` (`DraftStaleness`) - the latter two converters' `empty()` returns `null`, not a default
instance, since a column with no stored JSON means "never happened" here (a revision that didn't come from a
workbook import; a draft that isn't known stale), exactly the bug class `RealisedProfitsConverter` was fixed for in
`portfolio` (W-337e). **Plain lists of scalars** are `@ElementCollection` child tables instead, matching the shape
V5's baseline already chose for every other such field in this module (`GazetteLead.matchedTerms`/`.possiblyAffected`,
`RegimeElectionHistory.events`, `StoredConfirmation.rejectedFields`): `DraftComputation.lawAndExec` follows the same
pattern (`tax_draft_computation_law_and_exec`, `@OrderColumn` because `ComputationReportService` compares the list
with `equals`, which is order-sensitive).

**`tax_profiles`** (`profile/TaxpayerProfile.java`): `email` (`SearchableColumn`), `pan`/`name` (`EncryptedColumn`),
`pan_digest`, `kind`, `date_of_birth`/`disability` (as above), `residential_status`, `account_holder_id` (`holds_portfolio` dropped by V41, W-505b),
`date_of_death`, `erasure_requested_at`. Indexes: `email`; `pan_digest` unique (a bare `UNIQUE INDEX`, not a
partial one - Postgres already excludes `NULL` from a unique constraint, so a profile held for erasure, whose
digest is cleared, does not need a `WHERE` clause the way Mongo's sparse index needed one).

**`tax_family_members`**, **`tax_landlords`**, **`tax_lenders`**, **`tax_bank_accounts`**, **`tax_employers`**
(`profile/{FamilyMember,Landlord,Lender,BankAccount,Employer}.java`) - each `profile_id`-indexed (plain, except
`tax_employers`' unique `{profile_id, tan_digest}`), fields carried over field for field from the Mongo source with
the encrypted-field conversions above.

**`tax_profile_erasures`** (`profile/ProfileErasure.java`): `email` (`SearchableColumn`), `profile_id`,
`requested_at`, `erased_at`. No index, matching the Mongo source.

**`tax_year_workspaces`** (`workspace/TaxYearWorkspace.java`): `profile_id`, `tax_year_start`, `primary_draft_id`.
Unique `{profile_id, tax_year_start}`.

**`tax_filing_drafts`** (`workspace/FilingDraft.java`, new in V10): `workspace_id`, `profile_id`, `tax_year_start`,
`label`, `status`, `current_revision`, `inputs_json` (`EncryptedColumn`), `regime_election`, `acted_on_at`,
`archived_at`, `staleness` (opaque, above). Index `{workspace_id, status}`.

**`tax_draft_revisions`** (`workspace/DraftRevision.java`, new in V10): `draft_id`, `revision_number`,
`full_state_json`/`change_set_json` (`EncryptedColumn`), `changed_by` (`SearchableColumn`), `reopened`,
`imported_from` (opaque, above) **plus** `imported_from_workbook_sha256` - the one field of `WorkbookImport` pulled
out as its own column, because `DraftRevisionRepository.findFirstByDraftIdAndImportedFromWorkbookSha256` queries
into it; Spring Data JPA cannot derive a query path into a `@Convert`-mapped attribute, so the one field actually
queried is normalized out while the rest of the object stays opaque. Unique `{draft_id, revision_number}`.

**`tax_regime_election_history`** (`workspace/RegimeElectionHistory.java`) + child table
**`tax_regime_election_events`** (`history_id`, `tax_year_start`, `source_draft`): `profile_id`, `regime_code`,
`events` (`@ElementCollection`, `ElectionEvent` an `@Embeddable` record). Unique `{profile_id, regime_code}`.

**`tax_draft_computations`** (`compute/DraftComputation.java`, new in V10) + child table
**`tax_draft_computation_law_and_exec`** (`draft_computation_id`, `position`, `version`, ordered): `receipt`,
`email` (`SearchableColumn`), `draft_id`, `revision`, `result_json` (`EncryptedColumn`), `law_and_exec`
(`@ElementCollection`, ordered), `rule_checksums` (opaque, above), `computed_at`. Unique `receipt`; index
`draft_id`.

**`tax_plan_decisions`** (`compute/PlanDecision.java`, new in V87, W-944): `draft_id`, `step_kind`, `step_code`, `decision`, `decided_at`.
Unique `{draft_id, step_kind, step_code}`.

**`tax_followed_plans`** (`compute/FollowedPlan.java`, new in V87, W-945): `draft_id`, `revision`, `kept_at`, `plan_json` and `inputs_json`,
everything the plan was worked out from. Unique `draft_id`. `jobs/DraftRemoval` deletes both tables' rows with their draft.

**`tax_documents`** (`documents/store/StoredDocument.java`): `profile_id`, `tax_year_start`, `document_type`,
`sha256`, `uploaded_at`, `page_count`, `scanned` - nothing encrypted, same as the Mongo source. Unique
`{profile_id, sha256}`; index `{profile_id, tax_year_start}`.

**`tax_parse_attempts`** (`documents/store/StoredParseAttempt.java`): `document_id`, `parser_id`, `parser_version`,
`started_at`, `finished_at`, `outcome`, `fields_json`/`unmapped_text_json`/`parser_notes_json` (`EncryptedColumn`).
Index `{document_id, started_at}`.

**`tax_document_confirmations`** (`documents/store/StoredConfirmation.java`) + child table
**`tax_document_confirmation_rejected_fields`** (`confirmation_id`, `rejected_field`): `confirmed_by`
(`SearchableColumn`), `confirmed_at`, `accepted_json` (`EncryptedColumn`), `rejected_fields`
(`@ElementCollection`). No index beyond the primary key.

**`tax_document_bytes`** (`documents/store/TaxDocumentBytes.java`, new in V10) replaces the GridFS bucket: one row
per document, `document_id` the primary key (caller-assigned, the document's own id, no auto-generation), `bytes`
(`BYTEA`, already sealed by `FieldCipher.encryptBytes` before it reaches this column - no column-level converter),
`uploaded_at`. Index on `uploaded_at` for the retention sweep's `storedBefore`. `DocumentBytes` (the service, not
the entity) is now a plain repository-backed class, not a hand-built `@Bean`; `DocumentRemoval.removeAll` deletes
the bytes row inline, in the same transaction as the document/attempt/confirmation deletes above it, instead of
the Mongo-era's post-commit deferral (GridFS "took no part in" the transaction; a plain table row does).

**`tax_access_log`** (`protection/AccessRecord.java`): `principal` (`SearchableColumn`), `subject`, `subject_id`,
`read_at` (`Instant`) - never a value. No index beyond the primary key.

**`tax_job_failures`** (`jobs/JobFailure.java`): `job`, `subject`, `reason`, `failed_at` - the dead letter, never a
value. No index.

**`tax_job_leases`** (`jobs/JobLease.java`): the primary key is literally `job` (the Mongo source's `@MongoId`
field was named `job`, not `id` - kept as-is), plus `holder`, `expires_at`. No TTL index - unlike Mongo, Postgres
has no expiring-document feature; an abandoned lease (a crashed run) is reclaimed lazily by the next acquire
attempt's own `expires_at < now` check instead, the same choice `auth`'s `refresh_tokens` made (D-937 C3a). The
acquire itself is one atomic `INSERT ... ON CONFLICT (job) DO UPDATE ... WHERE tax_job_leases.expires_at < :now`
(`jobs/JobLeaseRepository.java`), replacing Mongo's `findAndModify`-upsert-plus-`DuplicateKeyException` trick
(`jobs/TaxJobRunner.java`).

**`tax_gazette_cursor`** (`gazette/GazetteCursor.java`): the one row, id fixed to `GazetteCursor.ID` (`"egazette"`),
`year`, `last_number`. Since the id is always this fixed value (never absent, so never auto-generated), auditing
never sees this row as "new" - `created_by`/`created_at` stay null even on the row's first save, the one
consequence of a true singleton with a caller-assigned, unchanging id; `updated_by`/`updated_at` still fill
correctly on every save, matching the Mongo-era's manually-set behaviour.

**`tax_gazette_leads`** (`gazette/GazetteLead.java`) + child tables **`tax_gazette_lead_matched_terms`** and
**`tax_gazette_lead_possibly_affected`** (both `lead_id` + one text column): `url`, `year`, `number`, `page`,
`matched_terms`/`possibly_affected` (`@ElementCollection`), `note`, `found_at`. Unique `url`.

`@PostConstruct` index initializers (`TaxProfileIndexInitializer`, `WorkspaceIndexInitializer`,
`DraftComputationIndexInitializer`, `DocumentIndexInitializer`, `JobIndexInitializer`) are gone (W-337f) - every
index above is declared on the Flyway migration instead, matching every other already-ported module. The `*_json`
fields that are `ReadingJson`'s own shape (not opaque-converter JSON) are unaffected by any of this: each value
still names its kind (`MONEY` with an exact-text `amount`, `FLAG`, `PERIOD`, `TEXT`), and a kind it never wrote is
still refused (`documents/store/ReadingJson.java`).

## 5. Behaviour

### Profiles and reference records (`profile/`)

- **Ownership and erasure hold (`profile/TaxProfileService.java:56` – `:82`):** `owned(email, profileId)` verifies that the profile exists, matches `email`, and has `erasureRequestedAt == null`, throwing the same `BadRequestException` in all three failure cases. `holdForErasure` stamps `erasureRequestedAt` and nulls `panDigest`, freeing the sparse unique index so the PAN can be registered again while the encrypted PAN stays until erasure (`:71` – `:78`).
- **One profile per account holder (`profile/TaxProfileService.java:114`):** creating or replacing a profile refuses an `accountHolderId` another active profile of the account already names; a profile is taxed on every trade of that holder (W-485, W-505b), and a body naming `holdsPortfolio` is refused.
- **Identifiers (`profile/Pan.java:9` – `:27`; `profile/Tan.java:7` – `:19`):**
  - `Pan` checks `^[A-Z]{5}[0-9]{4}[A-Z]$` and masks as `value.substring(0, 3) + "XXXXX" + value.substring(8)`.
  - `Tan` checks non-blank only and masks as `value.substring(0, Math.min(3, value.length())) + "XXXXXXX"`.
  - Both are stored encrypted (`EncryptedField`); uniqueness is enforced through keyed digests (`IdentifierDigest.of(...)`) on `tax_profiles.pan_digest` and `tax_employers.{profile_id, tan_digest}` (`TaxProfileService.java:89`; `TaxProfileReferenceService.java:64`).
  - No response record exposes a raw PAN or TAN (`TaxpayerProfileResponse.java:12`; `FamilyMemberResponse.java:15`; `EmployerResponse.java:9`; `LandlordResponse.java:9`; `LenderResponse.java:7`).
- **Access logging:** `TaxProfileService.all` and `.read` log `ReadSubject.PROFILE`, and `TaxProfileReferenceService.familyMembers` logs `ReadSubject.FAMILY_MEMBERS`, because profiles and family records carry disability data (`TaxProfileService.java:39`, `:46`; `TaxProfileReferenceService.java:49`).
- **Reference ownership:** every create/read/replace in `TaxProfileReferenceService` first calls `taxProfileService.owned(email, profileId)`, and `replace` verifies `profileId.equals(record.getProfileId())` (`:139` – `:156`). `requireHeld(profileId, landlordIds, lenderIds)` checks that newly added draft references belong to the profile (`:110` – `:123`).

### Workspaces, drafts and revisions (`workspace/`)

- **Workspace & draft creation (`workspace/DraftService.java:52` – `:65`, `:101` – `:124`):** `workspace(...)` looks up `{profile_id, tax_year}` and creates it if absent. `createDraft(...)` requires a non-blank label, writes a `FilingDraft` at status `DRAFT` and revision `0` holding `DraftInputsMapper.blank()`, appends revision `0` with `fullStateJson` set to that blank document, and sets `workspace.primaryDraftId` if the workspace had none.
- **Draft document & strict binding (`workspace/DraftInputs.java:30` – `:114`; `workspace/DraftInputsMapper.java:24` – `:98`):**
  - `DraftInputs` has six components: `entered` (`EnteredFacts`), `filing` (`Filing`: `dueDate`, `furnishedOn`, `advanceTaxPaid`, `taxAtSource`, `selfAssessmentPaid`, `declarations`, `refundGrantedOn`, `ofWhichByEmployer`, `revisedReturn`: the day the return was revised and the regime the first one used, W-631), `brought` (`LedgerSnapshot`), `thirdParties` (`landlordIds`, `lenderIds`), `evidence` (`EvidenceHeld`), `onboarding` (`Set<OnboardingStep>`: `PAY`, `PAY_STRUCTURE_AND_RENT`, `EMPLOYER_FUNDS`, `INVESTMENTS_AND_INSURANCE`, `OTHER_INCOME_AND_PROPERTY`; `OnboardingStep.java:8` – `:19`). Null `thirdParties`, `evidence`, `onboarding` default to `NONE` for backwards compatibility with older stored drafts (`DraftInputs.java:33` – `:37`).
  - **Income received by someone else (W-968b).** Add an `IncomeOfAnother` at `/entered/incomeOfOthers/-` once, on the draft of the person taxed. The recipient leaves it off their own draft. Supply the income as an `OtherSourceItem` in `item`. For money given to a spouse (`SPOUSE`) or a son’s wife (`SONS_WIFE`), give `givenOn` and leave `childMemberId` empty. The gift rule checks the relationship on that date. For `MINOR_CHILD`, give the family member’s `childMemberId` and leave `givenOn` empty. Select a `CHILD` without a recorded disability and leave out earnings from the child’s own work or skill. Income received on or after the day the child becomes an adult is refused. If that day falls after the first day and within the tax year, give each item’s `receivedOn`. A child already adult on the first day cannot be included. Next-year projections omit adult receipts and list the omission. A house or business given away, a child’s gains from selling shares and reinvested income are outside this feature.
  - In the old regime, up to ₹1,500 of each child’s net included income is exempt. The new regime allows no such exemption. The trace shows each full receipt and any exemption separately. Schedule OS, the deposit-interest deduction and the dividend surcharge calculation use the balance after applying the exemption to that child’s receipts in entry order. For [TY 2025-26](../taxplanning-build/sources/2026-12-31-income-of-others.md), ITR-2 and ITR-3 show each net amount after exemption on Schedule SPI. Copy the name, relationship and head beside it. EI.3 (ITR-1 C3) shows only the children’s exempt part. Add any other exempt income.
  - `DraftInputsMapper.MAPPER` enables `FAIL_ON_UNKNOWN_PROPERTIES`, registers `@JsonTypeInfo(Id.SIMPLE_NAME)` mix-ins for `FairMarketValueBasis` (`ListedTraded`, `ListedNotTraded`, `MerchantBankerValue`) and `Declaration` (`YesNo`, `Amount`), and adds map key deserialisers for `ComponentCode`, `DeclarationCode`, and `TaxYearId` (`DraftInputsMapper.java:26` – `:68`).
- **JSON Patch (`workspace/JsonPatchApplier.java:14` – `:107`):** operates on a `deepCopy()` of the document. Accepts only an array of `add`, `remove`, and `replace` operations; unescapes RFC 6901 pointer tokens `~1` → `/` then `~0` → `~` (`:103`); supports array append with `-` on `add` (`:70` – `:73`) and numeric indices `0|[1-9][0-9]{0,8}` (`:91`).
- **Save checks and append-only revisions (`workspace/DraftService.java:170` – `:210`):**
  1. Draft must be owned and `status.isEditable()` (`DRAFT` or `READY`; `DraftStatus.java:25` – `:27`).
  2. `currentRevision` must equal `expectedRevision` from `If-Match`.
  3. Applies patch, runs `DraftInputsMapper.requireBinds`, binds `DraftInputs`.
  4. Checks only **newly added** landlord/lender IDs against `thirdPartyReferences.requireHeld(...)`, so IDs previously stored on a draft whose reference row was later purged by retention do not block unrelated edits (`:200` – `:210`).
  5. Validates `evidence.requireFits(entered, taxYear)`: each positional list (`receiptedMonths`, `journeyExpenditure`, and `ChapterViiiEvidence`'s six lists) must be empty or the exact length of its corresponding `/entered/...` list, with every count/amount in `[0, enteredBound]`, every `qualifyingPayments` code present in `/entered/qualifyingPayments` and `≤` the sum paid under that code, and `agniveerOwnSubscription` present only when `/entered/agniveerCorpusFund` is present (`EvidenceHeld.java:48` – `:91`; `ChapterViiiEvidence.java:46` – `:70`).
  6. Validates `/filing/declarations` against the year's catalogue via `taxCalculator.requireAsked(...)` (`DraftService.java:204` – `:205`).
  7. Inserts `DraftRevision` at `expectedRevision + 1` **before** saving `FilingDraft` (`:192` – `:196`), storing the document as saved in `full_state_json` (W-578), setting `reopened = true` if the draft was `READY` and moving status back to `DRAFT`.
- **Optimistic concurrency & retry (`workspace/DraftSaveRetry.java:27` – `:77`; `workspace/DraftService.java:285` – `:311`):**
  - Two concurrent saves at the same revision both attempt to insert `{draft_id, expectedRevision + 1}` into `tax_draft_revisions`. The loser hits `DataIntegrityViolationException` and rolls back.
  - `DraftSaveRetry` runs outside `@Transactional` with `maxRetries = 5`, initial delay `20 ms`, multiplier `2`, max delay `500 ms`, jitter `10 ms` on `DataIntegrityViolationException` (`DraftSaveRetry.java:33` – `:40`). On retry, once the winner commits, `DraftService.save` sees `currentRevision != expectedRevision` and computes `conflictingPaths` by collecting every operation `path` from revisions `> expectedRevision` and keeping incoming paths where `one.equals(other) || one.startsWith(other + "/") || other.startsWith(one + "/")` (`DraftService.java:290` – `:311`). If all retries still collide, it throws `conflictAfterRace` (409, empty `conflictingPaths`).
- **Revisions and replay (`workspace/DraftService.java`, W-578):** every save stores the document as saved in `full_state_json` beside its `change_set_json`; `inputsAt(email, draftId, number)` starts from the latest revision at or before `number` that holds a full state, so old patches are never replayed past it, and logs `ReadSubject.DRAFT_REVISION`. A revision saved before W-578 whose replay cannot rebuild, or whose positional entry link had an entry removed from its list since, answers 400 "This revision predates entry ids and cannot be shown exactly" rather than showing a link that may be wrong.
- **Status lifecycle and regime election (`workspace/DraftStatus.java:7` – `:28`; `workspace/FilingDraft.java:73` – `:79`; `workspace/DraftService.java:243` – `:269`):**
  - Allowed transitions: `DRAFT → {READY, ARCHIVED}`; `READY → {DRAFT, ACTED_ON, ARCHIVED}`; `ACTED_ON → {ARCHIVED}`; `ARCHIVED → {DRAFT}`.
  - Moving to `ACTED_ON` stamps `acted_on_at` (UTC); moving to `ARCHIVED` stamps `archived_at` (UTC) and leaving `ARCHIVED` clears `archived_at`.
  - When moving to `ACTED_ON` with non-null `regimeCode`, `DraftService` sets `draft.regimeElection` and upserts `RegimeElectionHistory` for `{profile_id, regime_code}`, appending `ElectionEvent(taxYearStart, draftId)` if no event already exists for `taxYearStart` (`RegimeElectionHistory.java:58` – `:62`).

### Salary workbook import (`workspace/importing/`)

- **Isolated reading (`workspace/importing/SalaryImportConfig.java:10` – `:16`; `SalaryStructureWorkbook.java:28` – `:124`):** untrusted `.xlsx` bytes (up to `MAX_BYTES = 1_048_576`, `SalaryImportService.java:49`) are handed to a child JVM (`IsolatedChild.of(SalaryStructureWorkbook.class, settings.isolation())`) with budget `settings.isolation().uploadReadBudget()` (`SalaryImportService.java:176`). The child opens the first sheet with Apache POI `XSSFWorkbook`, locates header columns `Component`, `Annual Amount`, and/or `Monthly Amount` (case- and whitespace-normalised), reads up to `MAX_ROWS = 200` non-blank rows (`SalaryStructureWorkbook.java:30` – `:34`, `:48` – `:90`), formats numeric/cached-formula/string/boolean cells as plain text (`:108` – `:119`), and writes one `WorkbookRows` JSON object to `FileDescriptor.out` (`:40` – `:46`). The parent deserialises the reply with `STRICT` (`FAIL_ON_UNKNOWN_PROPERTIES`, `FAIL_ON_NULL_FOR_PRIMITIVES`, `FAIL_ON_MISSING_CREATOR_PROPERTIES`, `FAIL_ON_NULL_CREATOR_PROPERTIES`; `SalaryImportService.java:51` – `:54`, `:186` – `:192`).
- **Preview (`workspace/importing/SalaryImportService.java:64` – `:100`, `:195` – `:216`):**
  - Looks up the draft's tax year (`drafts.ownedDraft`) and loads `taxCalculator.payLineComponents(year)`.
  - Indexes components by normalised `code` and `displayName` (`trim`, collapse whitespace to single space, lowercase `Locale.ROOT`).
  - Parses amounts by stripping commas and requiring `\d+(\.\d{1,2})?`. If `Annual Amount` is present it is used (`fromMonthly = false`); else if `Monthly Amount` is present it is multiplied by `12` (`fromMonthly = true`); else empty (`:195` – `:212`).
  - Rows with blank label, no matching component, or no amount go to `returned` with an explanation; matched rows with an amount go to `matched` and sum into `matchedTotal`. Nothing is stored.
- **Apply (`workspace/importing/SalaryImportService.java:109` – `:173`; `workspace/DraftService.java:162` – `:168`):**
  - Re-runs `preview` on the uploaded file.
  - Verifies every returned row is decided **exactly once** (either in `decisions.mappings()` or `decisions.leftOut()`, with no duplicates, stray rows, or undecided rows; `:146` – `:161`).
  - Verifies every mapped `code` exists in the year's components, every mapped row has an amount, no component code appears twice across matched + mapped rows, at least one pay line remains, and `decisions.employment()` does not already contain `"components"` (`:119` – `:132`, `:164` – `:173`).
  - Builds a one-op JSON Patch `[{"op": "add", "path": "/entered/employments/-", "value": <employment with components>}]` and a `WorkbookImport(sha256, rowsApplied, rowsMapped, rowsLeftOut)` (`:133` – `:140`).
  - Saves via `draftSaves.importInto(...)` (`DraftSaveRetry` → `DraftService.importInto`), which first refuses if any earlier revision of the draft already imported the same `workbook_sha256` (`DraftService.java:164` – `:166`).

### Assembly and portfolio bridge (`assemble/`, `portfolio/`)

- **`EngineInputsAssembler` (`assemble/EngineInputsAssembler.java:43` – `:117`):** the sole builder of `EngineInputs` in the app.
  - `assemble(email, owned, regime, asOf)` (`:70`) builds from the draft its caller already read (W-396e, D-1162); `assemble(email, draftId, regime, asOf)` (`:57`) reads the owned draft and hands it on. It reads the profile, loads `CapitalGainsInput` via `CapitalGainsAdapter.inputFor(email, year)` only when the profile names an account holder (`profile.tradeHolder()`, `assemble/EngineInputsAssembler.java:77` – `:79`; else `CapitalGainsInput.none(..., "not-the-portfolio-holder")`), builds `Assessee` (`Huf` or `Individual`, `:88` – `:94`), `FamilySnapshot` from `FamilyMemberRepository` (`:96` – `:106`), `RegimeElectionSnapshot` marking every `RegimeElectionHistory` with `isElectedBy(year)` as `ElectionState.IN_EFFECT` (`:108` – `:116`), and `FilingFacts` from `draft.filing().toFilingFacts()` (`:66`).
  - `forCapitalGains(profile, year, regime, asOf, gains)` builds inputs with empty entries/ledgers and `FilingFacts.notYetFurnished(year.endsOn())` for read-only capital-gains and held-asset views (`:74` – `:78`).
- **`CapitalGainsAdapter` (`portfolio/CapitalGainsAdapter.java:41` – `:99`):** calls `CapitalGainsSummaryService.summaryFor(email, new FinancialYear(year.startYear()).label())`, drops all-nil buckets (`:60` – `:71`), maps each bucket's `BucketFacts` (asset type, STT on acquisition/transfer, acquisition mode & corporate action, dates, venues — never portfolio's own term, `:74` – `:78`), and passes every coded charge plus non-zero `miscRupees` under code `"MISC"` (`:87` – `:94`), converting every rupee double via `MoneyBridge.fromTMoney`.
  - `assembleAsItStands(email, owned, asOf)` takes the regime the draft elected, else the one that applies with nothing done
    (`TaxLaw.standingRegime`): an earlier old-regime choice that continues, or the year's default. The forecast, calendar, claims,
    completeness, onboarding, claim integrity, document checklist and reconciliation read it (W-082e, D-1559).
  What was sold or is held is named by the instrument's kind (`assetCodeOf`, W-650h): an exchange-traded fund's unit as `MUTUAL_FUND`, a REIT's or
  InvIT's as `BUSINESS_TRUST`, though each is stored as `EQUITY`; `HeldAssetsViewService` reads a lot the same way.
- **`IntradayTradesAdapter` (`portfolio/IntradayTradesAdapter.java`):** maps `IntradayTradesService.tradesFor` to the engine's intraday trades, which `EngineInputsAssembler` puts beside the gains; refuses a year with a day not squared off (W-621, D-1556). The capital gains view does not call it.
- **`MoneyBridge` (`portfolio/MoneyBridge.java:14` – `:44`):** one-way lossless bridge from canonical `double` rupees (`TMoney`) to exact `Money`: refuses NaN/infinite and any value with `BigDecimal.valueOf(v).stripTrailingZeros().scale() > 2` (`:26` – `:37`). `toTMoney(Money)` always throws `UnsupportedOperationException` (`:40` – `:43`).

### Computations, advisory views, reports and held assets (`compute/`)

- **Compute & store (`compute/DraftComputationService.java:84` – `:134`):** assembles inputs at `LocalDate.now(clock)`, runs `taxCalculator.compute(inputs)`, computes a `Band(bill, billWithRoomsFilled(inputs, openFamilies), coarseSentence)` whenever any of the 5 `OnboardingStep`s is unanswered (`:115` – `:121`), appends `BAND_NOT_INCLUDED` beside `NOT_INCLUDED` while coarse, saves `DraftComputation` (encrypted `result_json`, clear `law_and_exec`, `rule_checksums` of every trace rule read, UTC `computed_at`), and calls `draftService.clearStaleness(draftId)`.
- **First figure (`compute/DraftFirstFigureService.java:41` – `:83`):** creates a draft, applies one patch adding a single `SPECIAL_ALLOWANCE` employment with `grossPay` (`employerKind = "OTHER"`), `/filing/dueDate`, and `OnboardingStep.PAY` answered (`:67` – `:82`), calls `compare`, then computes and stores every compared regime (chosen first, deduplicated).
- **Compare regimes, choose form, optimise (`compute/DraftComputationService.java:138` – `:186`; `HrSupportTable.java:23` – `:87`; `OptimiserSettings.java:15` – `:37`):**
  - `compare` runs `taxCalculator.compareRegimes` under the year's default regime and labels the answer coarse when any onboarding step is unanswered.
  - `chooseForm` delegates to `taxCalculator.chooseForm(inputs, new ReturnKind(returnKind))`.
  - `optimise` enforces `verificationBreadth <= app.tax.optimiser.exhaustive-breadth` (`OptimiserSettings.breadthFor`), runs `taxCalculator.optimise` under the default regime, and joins each changed pay component and employer fund with its `HrSupportLikelihood` (`HIGH`, `MEDIUM`, `LOW`, `EMPLOYER_DISCRETION`, `NOT_APPLICABLE`) loaded at startup from `data/tax-planning/hr-support.json` (`DraftOptimisation.java:24` – `:31`; `HrSupportConfig.java:10` – `:13`).
- **Advisory views (all read-only, stored nowhere; regime is `draft.regimeElection` if set, else `taxCalculator.defaultRegime(year)`, `DraftForecastService.java:55` – `:59`):**
  - **Forecast (`DraftForecastService.java:43` – `:83`):** computes `liability = bill + Σ interestAndFees`, `otherCredits = credits − byEmployer` (`byEmployer` the sum of each employment's projected runs, replacing the stated part in the engine's tax at source, where every employment has its employer year and the part is stated — `byEmployerBasis` `PROJECTED`; else the stated part, W-465), `rounding = finalAmount − (liability − byEmployer − otherCredits)`, `settlement` (`PAYABLE_NOW` / `REFUND_AFTER_FILING` / `NIL`), and `payableBy` (earliest advance-tax instalment `≥ asOf` with `stillOwed > 0`, else `dueDate`).
  - **Calendar (`DraftCalendarService.java:48` – `:164`):** measures every cost as of `measuredAsOf = max(dueDate, today)`. Produces dated entries sorted by date for: each `ADVANCE_TAX_INSTALMENT` (`costOfNotPaying` by adding a payment on the instalment date), `DEFERMENT_RELIEF_PAID_BY` (when `reliefPaidBy` is present), each positive-saving `DEDUCTION_PAID_BY` on `taxYearEnd` (`priceDeductionRoom`), each cheaper non-elected `REGIME_ELECTION` with a deadline (`regimeElection`), and `RETURN_DUE` (cost vs on-time filing, or 1 day late when not yet furnished and before due date), whose `note` carries the computation's notice where the date stated is not the law's (W-628).
  - **Completeness & Onboarding (`DraftCompletenessService.java:48` – `:86`; `DraftOnboardingService.java:49` – `:96`):** `completeness` merges `priceDeductionRoom` and `priceRentRoom`, drops zero-worth items, sorts descending by `worth` then `rule`, surfaces the top `SURFACED = 5` with their sum and the remainder. `onboarding` lists all 5 `OnboardingStep`s in enum order, attaching `rentRoom` to open `PAY_STRUCTURE_AND_RENT`, `deductionRooms` to open `INVESTMENTS_AND_INSURANCE`, and `NOT_MEASURED` text to open `PAY`, `EMPLOYER_FUNDS`, and `OTHER_INCOME_AND_PROPERTY`, plus `next` = first unanswered step.
  - **Claims (`DraftClaimsService.java:50` – `:103`):** returns `claimed` (`priceClaims` with `FinalAmount` and step dates resolving `TAX_YEAR_END` / `RETURN_DUE`) and `notClaimed` (remaining `claimPlaybooks`, unmeasured).
  - **Claim integrity & Document checklist (`DraftClaimIntegrityService.java:58` – `:170`; `EvidencedFacts.java:28` – `:153`; `ChapterViiiCuts.java:24` – `:137`; `ParticularsOnFile.java:18` – `:38`; `DraftDocumentChecklistService.java:57` – `:164`):**
    - `EvidencedFacts` + `ChapterViiiCuts` build modified `EnteredFacts` cutting each entered family to its held evidence (tenancy rent apportioned by `receiptedMonths / monthsOccupiedIn(taxYear)`, journey shares apportioned in paise with last traveller taking the remainder, qualifying payments filled in order up to the code's evidenced total, donations held to zero omitted).
    - `claimIntegrity` runs the draft as-is, with all evidence cut (`supported`), and once per entered `EvidenceKind` held to nothing to discover which `EXEMPTION`/`DEDUCTION` rules each kind affects, reporting `allowed`, `evidenced`, `gap`, `limitedBy` and pack sentences (plus landlord particulars only when a computation notice names the rule, said per rented tenancy from `thirdParties.tenancyLandlords`, W-464).
    - `documentChecklist` maps every claimed playbook's `guidance.evidence()` records (`RENT_RECEIPTS`, `JOURNEY_EXPENDITURE`, `QUALIFYING_PAYMENT`, `HEALTH_PAYMENT`, `DONATION`, `DEPENDANT_SUPPORT`, `LANDLORD_PARTICULARS`, `LENDER_PARTICULARS`, `LENDER_CERTIFICATE`, `NOT_RECORDED`) to `HELD` / `NOT_HELD` / `NOT_ASKED` / `NOT_RECORDED`; the landlord and lender particulars are read per tenancy and per loan from the draft's links (`ThirdPartyParticulars`, W-464).
  - **Reconciliation (`DraftReconciliationService.java:65` – `:116`):** gated by `DocumentSwitch.requireEnabled(settings)` (503 when off); selects stored documents of the draft's profile & tax year whose `CertificateLayout` defines comparisons, takes each document's latest confirmed parse attempt, logs `ReadSubject.DOCUMENT` per used certificate, runs `EmployerAssembly.assemble` and `Reconciliation.reconcile` against a fresh computation, and lists unconfirmed document IDs.
- **Capital-gains view & Held assets (`CapitalGainsViewService.java:35` – `:56`; `HeldAssetsViewService.java:46` – `:123`; `HeldAssetsWorkbook.java:13` – `:43`):**
  - Both require the profile to name an account holder (`profile.tradeHolder()`).
  - `CapitalGainsViewService` computes realised buckets reading the year on its last day (`year.endsOn()`, W-396c) and optionally delegates held lots to `HeldAssetsViewService.lots(...)`.
  - `HeldAssetsViewService` reads the holder's open lots (`OpenLotsService.openLots`, those with `quantity > 0`), calls `taxCalculator.termIfSold` as if sold on `asOf` (default today), checks `decidedLater` when `longTermFrom > year.endsOn()` (re-evaluating in the later year's pack or emitting a note if no pack ships for it), turns per-lot `IllegalArgumentException` into a lot note instead of failing the request, filters by optional `term`, and totals quantities per listed stock across all lots of that stock. `HeldAssetsWorkbook` exports the exact two tables as sheets `LOTS` and `TOTALS`.
- **PDF report (`ComputationReportService.java:35` – `:171`):** loads the stored `DraftComputationView` (via `byReceipt`, which verifies ownership and logs `COMPUTATION` read) and its stored `rule_checksums`. Never recomputes figures: groups stored trace steps by `kind` in first-seen order, marks each line with `RULE_NOT_RECORDED` / `RULE_CHANGED_SINCE` / `NOT_VERIFIED` by comparing pinned vs current rule checksums and verification levels (`:156` – `:170`), adds `packNote` when `lawAndExec` differs from current `packVersions` and `coarseNote` when `coarse` is true, fills the year's `DISCLAIMER` with `InstrumentCitations`, processes Thymeleaf template `templates/taxplanning/computation-report.html`, and renders PDF via Flying Saucer `ITextRenderer` with embedded `fonts/NotoSans-Regular.ttf` and `NotoSans-Bold.ttf`.

### Documents (`documents/`)

- **Upload (`documents/DocumentService.java:69` – `:95`; `documents/store/DocumentBytes.java:41` – `:53`):** the switch, then the profile's owner (`TaxProfileService.owned`), then a parser for the form and a layout for the year. The SHA-256 of the bytes (`documents/parser/DocumentContent.java:23` – `:29`) is looked up under the profile first: the same bytes return the stored document (`DR 05` M7), and two uploads racing to store them meet the unique index, the loser answering the winner's document (`:87` – `:91`). New bytes are checked in this order, so the PDF library never reads an unscanned file: size, the ClamAV scan, the `%PDF-` start, then the page count read in a child process within `upload-read-budget`. Then they are sealed into `tax_document_bytes` under the document's own id (W-337f: a plain table row, not a GridFS bucket). `StoredDocument.scanned` records whether the scan was on (`:86`); `ParseRequests.request()` wakes the parse job (`:92`), which is part four's.
- **Malware scan (`documents/store/MalwareScan.java:14` – `:92`):** clamd's `zINSTREAM` over TCP to `scan.host:scan.port`, in 64 KiB chunks each led by its 4-byte length, ended by a zero length; it fails closed: only `stream: OK` passes, a reply ending ` FOUND` is the 400 (the signature name alone is logged), anything else is a 503. Off (`scan.enabled=false`), it passes every file without connecting, and `DocumentBytesConfig` logs `"The malware scan is off: uploads are stored unscanned (W-131h)"` once per start (`documents/store/DocumentBytesConfig.java:22` – `:25`).
- **Parsing (`documents/parser/`):** `DocumentParsers` holds one parser per form; two for one form fail the start (`documents/parser/DocumentParsers.java:29` – `:39`). It checks that the bytes are the document's, times the run in UTC and makes the `ParseAttempt` with a fresh id (`:44` – `:59`). The one parser is `Form130Parser`, id `form-130`, version `4` (`documents/parser/Form130Parser.java:23` – `:44`), reading against the year's layout from the pack (`src/main/resources/rulepacks/timeline/forms/certificates/FORM_130.json`: 6 part headings, 3 Part B tables, 17 printed sums, 2 agreements, 7 comparisons). `CertificateReading` (`documents/parser/CertificateReading.java:50` – `:254`) never throws on a bad document; every failure is a `FAILED` reading with its reason (`:52` – `:68`): no layout in force, a password, an unreadable PDF, no text layer ("a scanned page is not read yet"), or no first part heading (`"Not a Form No. 130: no PART A"`, `:88` – `:91`). Otherwise:
  - **L1, labels (`documents/parser/LabelMatch.java:11` – `:174`):** each top part's lines are found in printed order by their label, a cursor only moving forward. A label's words may break across lines, with or without a hyphen; quotes and U+2010 hyphens are folded; a gap wider than 12 pt (`COLUMN_GAP`, `:20`) separates the label from its value cells. Words come from `PrintedText`: runs within 2 pt of a baseline are one line, within 0.8 pt one word (`documents/parser/PrintedText.java:26` – `:28`). A top part not printed is noted ("… is not in this certificate") and leaves the reading whole; a line or a group heading not found is noted and makes it `PARTIAL` (`documents/parser/CertificateReading.java:137` – `:147`, `:167` – `:172`).
  - **Tables (`documents/parser/TableReading.java:21` – `:350`; `documents/parser/HeadingMatch.java:10` – `:96`):** each Part B table by its title, then each column heading by its own words (up to 8 lines below the title, `TableReading.java:32`; a heading may wrap 3 lines, `HeadingMatch.java:19`), rows up to the Total row. A value goes to the column whose reach (halfway to the neighbouring headings) holds its centre, unless it reaches under another heading (`TableReading.java:267`). The untitled, one-row and captioned table shapes stay for a later form, each tested on its own, though no shipped layout uses them (D-749).
  - **L2, values (`documents/parser/CertificateReading.java:185` – `:211`; `documents/parser/CellReading.java:16` – `:72`):** a value cell is read by its line's kind: `AMOUNT` (numbers only, Indian or Western grouping or none, an optional leading minus, at most two decimals, exactly one per printed column, a multi-column line one field per column), `YES_NO`, `PERIOD` (`dd/mm/yyyy to dd/mm/yyyy`, strict days), anything else `TEXT`. A cell that does not read keeps its text with no value, is noted `"Not read: <path> (<text>)"` and makes the reading `PARTIAL` — never zero.
  - **Unmapped text (`documents/parser/CertificateReading.java:240` – `:254`):** words inside a printed part that no heading, label or value claims, line by line, other than the layout's own column headings, make the reading `PARTIAL`.
  - **L3, inference (`documents/parser/Inference.java:15` – `:88`):** where exactly one cell of a printed sum is unknown (nothing printed, or its line not found) and every other is read, that cell is solved, at confidence 0.80, noted `"Inferred <cell> from the sum printed for <target>"`, repeated until nothing more is determined. A cell printing text L2 could not read is never replaced.
  - **Contradictions (`documents/parser/Contradictions.java:22` – `:205`):** a sum whose cells are all read must hold exactly (`:90` – `:103`); a table's Total amount must equal its rows (`:109` – `:125`); a period must lie in the tax year with its first day not after its last (`:59` – `:70`); the standard deduction must fit row A's regime, else `"… Which regime did your employer apply?"` (`:142` – `:173`); the cess must be the year's rate × (tax + surcharge − rebate) within ₹10 (`:176` – `:194`). A contradiction is never resolved by picking a side: both figures are named and each cell drops to confidence 0.50, and any contradiction makes the reading `PARTIAL` (`documents/parser/CertificateReading.java:97` – `:100`). An agreement beyond its tolerance (Part B's total tax deducted against row 21 or Annexure-II's row 17, ₹10, `src/main/resources/rulepacks/timeline/forms/certificates/FORM_130.json:1476` – `:1489`) is only shown as a `"Differs: …"` note (`Contradictions.java:76` – `:87`).
  - **Confidence:** 0.95 a label found with nothing to read, 0.90 a value read (`documents/parser/CertificateReading.java:37` – `:39`), 0.80 inferred, 0.50 contradicted (`documents/parser/Contradictions.java:33`).
- **Reading back and confirming (`documents/DocumentService.java:97` – `:139`; `documents/ConfirmedRows.java:24` – `:55`; `documents/Corrections.java:29` – `:60`):** the parse view shows the latest attempt by `started_at`, and the employee PAN only as whether it matches the profile's, trimmed and upper-cased (`documents/DocumentService.java:165` – `:174`; `documents/ParseView.java:10` – `:12`). A confirmation names the latest attempt; `accepted` rows are taken as read, `corrected` rows are read from text by the kind of the value read, or of the layout's line for a row the parser did not read; `rejected` rows must have been read. It is stored only when the confirmed employee PAN (the layout's `EMPLOYEE_PAN` fact) matches the profile's (B9-73). Nothing read is used until a confirmation exists (`documents/ingest/DocumentConfirmation.java:7` – `:10`).
- **Assembly (`documents/assembly/EmployerAssembly.java:19` – `:144`):** a year's confirmed certificates read together, each found by the facts its layout names, never by path. Mode (`:49` – `:52`): no Part C is `WITHOUT_PART_C`, a Part C on every certificate `PER_EMPLOYER`, one Part C beside several certificates is `LAST_EMPLOYER_CONSOLIDATED` only when every certificate carries a period and the Part C holder ends strictly after every other (`isLastEmployerPartC`, `:103` – `:111`), anything else `MIXED`. Notices: a gap or an overlap between employers' periods (`ATTENTION`, `:79` – `:100`); a consolidating Part C whose row 1(e) is nil (`ACTION_REQUIRED`, `TDS-SAL-12B-001`, `:114` – `:122`); several employers' standard deductions above one year's ceiling for the regime row A states (`ACTION_REQUIRED`, `SAL-STDDED-001`/`-002`, `:128` – `:143`).
- **Reconciliation (`documents/reconcile/Reconciliation.java:19` – `:218`):** read by part two's `DraftReconciliationService`. A `MIXED` year answers `CANNOT_COMPARE` with `MIXED_YEAR`'s sentence and no lines (`:51` – `:53`). Otherwise each layout comparison (`src/main/resources/rulepacks/timeline/forms/certificates/FORM_130.json:1490` – `:1525`) whose printed figure and computed figure both exist becomes a `ReconciliationLine` (`difference` = printed − computed). The printed figure is the one Part C covering the year (`:81` – `:93`), or, for Part B's table Total with several certificates, the sum over them (`:109` – `:113`). The computed figure is a total or a trace node's last output (`:147` – `:155`). Reasons (`:178` – `:199`): a summed Total short beyond ₹10 takes the employers' errors (`:120` – `:145`); else a comparison's own reason by direction (`whenHigher`/`whenLower`, `:170` – `:176`); a zero difference keeps a pairing reason (`TAXSUM`); ₹10 or less is `ROUNDING`; then `REGIME_DIFFERS`, `CAPITAL_GAINS`, or the own reasons of the lines above. Ten closed reasons, each `EXPECTED` or `EMPLOYER_ERROR` with its rule and sentence (`documents/reconcile/ReconciliationReason.java:11` – `:40`). Verdict (`documents/reconcile/Reconciliation.java:206` – `:214`): all within ₹10 `MATCHED`; every differing line explained by `EXPECTED` reasons `MINOR_DIFFERENCE`; else `MATERIAL_DIFFERENCE` (`documents/reconcile/Verdict.java:4` – `:12`). `explanations` carries each reason's sentence once, in line order (`documents/reconcile/Reconciliation.java:76` – `:78`).
- **Removal (`documents/store/DocumentRemoval.java`):** confirmations, then attempts, then documents, so a run cut off part-way leaves no confirmation without its attempt; the `tax_document_bytes` row goes last, inline in the same transaction (W-337f removed the Mongo-era's post-commit deferral — GridFS "took no part in" the transaction, a plain table row does). Profile erasure and retention (part four) both come through here.

### Isolation (`isolation/`, `documents/parser/`)

- **`IsolatedChild` (`isolation/IsolatedChild.java:16` – `:143`):** runs one `main` of the application's own jar (through Spring Boot's `PropertiesLauncher` inside the jar, `:63` – `:68`) as `/bin/sh -c "ulimit -t <cpu-seconds> && exec …"`, or, when the application runs as root, through `/bin/su … -- nobody` (`:50` – `:57`). The JVM gets `-Xmx<heap-mebibytes>m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:-UsePerfData`, every Java socket sent to a dead SOCKS proxy (`127.0.0.1:9`) and `jdk.net.hosts.file=/dev/null` (`:58` – `:62`). `run` (`:78` – `:113`) clears the environment (the database password and keys stay behind, `:84` – `:85`), feeds the input on one virtual thread and reads at most `max-reply-bytes` + 1 on another, killing a flood (`:116` – `:124`). A reply over the cap, a run past its budget or a non-zero exit is a `ChildReply.Failed` with its reason (`isolation/ChildReply.java:4` – `:21`), and the child is killed whatever happens (`isolation/IsolatedChild.java:111`). **Accepted gap (D-770):** the network is cut inside the JVM, not by the operating system (`:22` – `:23`). Part one's salary-workbook import uses the same class.
- **`IsolatedPdfRead` and `PdfReadChild` (`documents/parser/IsolatedPdfRead.java:13` – `:84`; `documents/parser/PdfReadChild.java:12` – `:51`):** `PdfReadChild` is the only code that hands untrusted bytes to PDFBox. It has no Spring, rule pack or database, and replies one `PdfText(outcome READ / PASSWORD / UNREADABLE, pages, words, reason)` as JSON. The application parses that strictly (unknown, missing or null properties refused, `IsolatedPdfRead.java:24` – `:27`, `:73` – `:79`), and every child failure becomes an `UNREADABLE` reading with its reason (`:66` – `:71`, `:81` – `:84`). Page count at upload within `upload-read-budget`, words in the parse job within `parse-budget` (`:52` – `:60`).
- **`ProcessProtection` (`documents/parser/ProcessProtection.java:12` – `:61`):** before the first reader starts (`documents/parser/DocumentParsersConfig.java:20` – `:31`), the application marks itself non-dumpable on Linux through `prctl(PR_SET_DUMPABLE, 0)` and reads it back. A process of its own user, such as the reader, can then not read its `/proc/<pid>/environ`, `mem` or `maps`. Still dumpable after the call is a failed start; off Linux the call is skipped with a log line. The start log states how PDFs are isolated and that the operating system's network is not cut (`DocumentParsersConfig.java:25` – `:30`).

### Protection and erasure (`protection/`, `erasure/`)

- **`TaxAccessLog` (`protection/TaxAccessLog.java:10` – `:27`):** each read of special-category data appends one `AccessRecord` (who, which subject, when, never a value) inside the read's own transaction. Nothing updates one. Only the erasure of what it names (`AccessRecordRepository.deleteBySubjectIdIn`, `protection/AccessRecordRepository.java:8` – `:9`), the erasure of the reader's account, and the log retention job (a year after the read) delete it.
- **Erasure on request (`erasure/ErasureService.java:15` – `:40`):** `TaxProfileService.holdForErasure` stamps `erasure_requested_at` and clears `pan_digest`, so the PAN can be registered again at once (`profile/TaxProfileService.java:71` – `:78`). From then on the profile reads as absent everywhere. A `ProfileErasure` record is kept apart from the profile, so a restore from an older snapshot cannot undo the request. The receipt names `eraseOn` = request + `app.privacy.erasure-hold`, the five kinds of data erased, why they are held until then, and the privacy contact.
- **Whole-account erasure (`erasure/TaxAccountErasure.java:22` – `:77`):** `TaxAccountErasure` is the tax module's `PersonalDataHolder` (notice part `tax-planning`). `hold` holds every active profile of the account; `erase` removes each profile through `ProfileRemoval`, then what is kept by email: draft computations, the person's own reads, and their profile-erasure records. `reapply` (after a restore) removes again each profile erased since the snapshot, and holds again each still waiting.

### Jobs (`jobs/`)

- **Framework:**
  - `TaxJob` is a name, a lease timeout and `run(JobContext)`; every job is idempotent, so a run cut off is completed by the next, and no retry policy is kept (`jobs/TaxJob.java:5` – `:17`).
  - `TaxJobRunner.run` takes the lease with one atomic statement (`jobs/JobLeaseRepository.java`, W-337f): `INSERT ... ON CONFLICT (job) DO UPDATE ... WHERE tax_job_leases.expires_at < :now`, so a live lease's row simply doesn't update and the acquire reports zero rows affected — replacing the Mongo-era's `findAndModify` upsert plus `DuplicateKeyException`-on-collision trick. It runs the job as the job's own name for auditing, and removes the lease it holds when done (`jobs/TaxJobRunner.java`). A failure inside a job is not caught: it reaches the caller, and the lease lapses at its timeout.
  - `JobContext.holdsLease` checks the run's own holder against an unexpired lease before each change (`jobs/TaxJobRunner.java:60` – `:63`), so a run overtaken while slow stops. `refuse` upserts a `tax_job_failures` row keyed by `(job, subject)` (updating `reason` and `failed_at` when an open refusal recurs) and logs at ERROR (`jobs/JobContext.java:30` – `:46`; W-488). Open refusals are read newest-first and dismissed through `TaxJobController` (`GET` / `DELETE /api/v1/admin/tax/jobs/failures`, `SUPER_USER`, `jobs/JobFailureService.java`).
  - **When jobs run:** `TaxJobSchedule` exists only with `app.tax.jobs.enabled=true` (off in all three yamls, W-336). It schedules six jobs by cron, the Gazette watch only while its own switch is on, and runs the staleness sweep at every start (`jobs/TaxJobSchedule.java:13` – `:74`). On request, `TaxJobDirectory` runs any job by name through the same runner and lease (`jobs/TaxJobDirectory.java:10` – `:37`). `ParseRequests` starts a parse run after an upload only where the schedule exists (`jobs/ParseRequests.java:7` – `:20`).
- **`auto-archive` (`jobs/AutoArchive.java:17` – `:63`, lease 30 min):** archives each `DRAFT` whose `audit_metadata.updated_at` is before now − `archive-after` (in UTC, as auditing writes it since W-402, D-959). It skips its workspace's primary draft and any draft of a profile held for erasure.
- **`retention-purge` (`jobs/RetentionPurge.java:22` – `:114`, lease 1 h), in order:**
  1. Erases each profile held for at least `erasure-hold`: its `ProfileErasure` is marked erased first, then `ProfileRemoval` runs (`:87` – `:102`).
  2. Deletes archived drafts never acted on whose `archived_at` is before now − `purge-archived-after`.
  3. Deletes drafts ever acted on once today is after the end of tax year (start year + `TaxLaw.longestCarryForward(year)`), the span read from the rule pack. A year with no such span is refused and kept (`:67` – `:80`).
  4. Runs `DocumentRetention`.
  5. Runs `ThirdPartyRetention`.

  Each delete checks the lease first.
- **`DraftRemoval` (`jobs/DraftRemoval.java:12` – `:38`):** in one transaction, a draft's computations, revisions, and any `tax_job_failures` row naming it (`JobFailure.forDraft`); it unsets the draft as its workspace's primary, then deletes the draft. The access log and the regime election history stay.
- **`ProfileRemoval` (`jobs/ProfileRemoval.java`):** in one transaction: every draft (through `DraftRemoval`), then the access records naming the profile, any of its drafts, any of its receipts or any of its documents, and any `tax_job_failures` rows naming its documents, landlords or lenders (`JobFailure.forDocument`/`forLandlord`/`forLender`). Then its documents with what was read from them (`DocumentRemoval`, the bytes row now inline, not after commit). Then every `profile_id`-scoped record — family members, employers, landlords, lenders, bank accounts, workspaces and regime election history — each via its own repository's `deleteByProfileId` (W-337f replaced a single raw `MongoTemplate.remove` loop over all seven with these). Last, the profile itself.
- **`DocumentRetention` (`jobs/DocumentRetention.java`):** for each distinct `tax_year` of `tax_documents`, deletes the year's documents (and any `tax_job_failures` rows naming them) once the same span as filed drafts has ended; a year with no span is refused and kept. Then deletes `tax_document_bytes` rows older than `orphan-after` that no document names, left by an upload race or a removal cut off part-way.
- **`ThirdPartyRetention` (`jobs/ThirdPartyRetention.java`):** a landlord or lender (and any `tax_job_failures` row naming it) is deleted once today is after the end of its last supported tax year + `third-party-after`. That year is the later of the latest year of a draft naming it and the year it was last entered or changed (`audit_metadata` updated, else created). A record with neither date is refused and kept.
- **`parse-documents` (`jobs/ParseDocuments.java:32` – `:132`, lease 10 min):**
  - A document is due while every attempt at it failed and none was by the current parser version (`:73` – `:84`); a profile held for erasure is not read.
  - Bytes that cannot be read are refused (a failure row). Bytes whose SHA-256 is not the document's become a `FAILED` attempt.
  - Otherwise the parse runs on a daemon thread within `parse-budget`. Past it the thread is interrupted and abandoned, and the attempt is `FAILED` with `"The parser took longer than PT30S"`; a parser that throws is `FAILED` with `"The parser stopped: <exception class>"` (`:102` – `:120`). The PDF itself is read in part three's child process.
- **`account-erasure` (`jobs/AccountErasure.java:12` – `:45`, lease 1 h):** runs `shared.privacy.AccountErasureService` over accounts whose purpose has lapsed, then those whose hold has passed. The work is the shared module's; it runs here for the lease and the dead letter.
- **`log-retention` (`jobs/LogErasure.java:18` – `:48`, lease 1 h):** `shared.privacy.LogRetention` erases the app-wide logs. This job then deletes `tax_access_log` rows with `read_at` at or before `LogRetention.cutoff`, `ProfileErasure` records erased by then, and `tax_job_failures` rows with `failed_at` at or before `cutoff` (W-488). Each step is a delete by date.
- **`staleness-sweep` (`jobs/StalenessSweep.java:24` – `:111`, lease 30 min):** for each `READY` or `ACTED_ON` draft of a profile not held, takes its latest computation (by revision, then `computed_at` with none first, then receipt, `:39` – `:41`). If the law and exec versions it ran under (`law_and_exec`, or for an older one the copy inside `result_json`, `:104` – `:111`) differ from the pack's current versions, it sets `FilingDraft.staleness` with the rules whose checksum changed or which the pack no longer holds. It never recomputes, and a draft already flagged against the same current versions is left alone. A year with no shipped pack is refused.

### Gazette watch (`gazette/`)

- **`gazette-watch` (`gazette/GazetteWatch.java:16` – `:140`, lease 60 min):** with no cursor it refuses ("no cursor: seed it with PUT /api/v1/admin/tax/gazette-cursor"). Otherwise it reads the numbers after the cursor, one request every `pause`, up to `max-numbers-per-run`, while it holds the lease (`:65` – `:82`).
  - A copy found is matched, recorded as a lead if it is one (a second insert of the same URL is ignored), and the cursor moves to it.
  - After `misses-to-stop` missing numbers in a row it stops, unless the clock's year is later than the folder's. Then it tries the next year's folder once, continuing the numbers after the cursor, since numbers run on across years (`:71` – `:79`).
  - A copy larger than `max-document-size` is a lead on page 0, noted "too large to read … open it" (`:88` – `:90`).
  - A fetched copy that cannot be read (`UncheckedIOException` from `GazetteMatcher`: not a readable PDF, the child out of time or refused, or its reply not understood) is logged at `WARN`, recorded as a lead on page 0 noted with `GazetteMatcher`'s reason and `"; open it"`, and the cursor moves past it (`:95` – `:98`; W-398c, W-484).
  - The watch never writes a pack.
- **Fetching (`gazette/GazetteCopies.java:8` – `:34`; `gazette/GazetteWatchConfig.java:9` – `:23`):** `GET <base-url>/<year>/<number>.pdf` with the watch's own User-Agent and a connect and read timeout. 404 is absence; any other non-2xx throws, so the run fails with the cursor still before that number. The body is read to at most one byte past the size limit.
- **Matching (`gazette/GazetteMatcher.java`, `gazette/GazetteReadChild.java`; W-398f):** the copy is read in a child process under the watch's `limits` and `read-budget` (`isolation/IsolatedChild`, as an upload's PDF is), by `GazetteReadChild`, the only code besides `PdfReadChild` that hands bytes to PDFBox (`ArchitectureTest.only_children_read_pdfs`). It reads page by page with PDFBox's text stripper, whitespace collapsed and typeset hyphens closed ("Income -tax" → "Income-tax"). The first page by which the copy has named any `lead-when-any` term, or all `lead-when-all` terms, makes it a lead; that page and the next two are searched for "section N of the Income-tax Act, 1961 / 2025", and the child replies the page, the terms and the sections (`GazetteReading`). `GazetteMatcher` reads the reply strictly and lists each shipped rule citing a section (`TaxLaw.provisionsCited`) as `possibly_affected`, for triage only. An unreadable copy, a child past its limits or a reply not understood is an `UncheckedIOException` naming why.

### Worked examples (by hand)

1. **PAN and TAN masking (`profile/Pan.java:20` – `:22`; `profile/Tan.java:16` – `:18`):**
   - `ABCDE1234F`: first 3 = `ABC`, middle 5 replaced by `XXXXX`, from index 8 = `4F` → **`ABCXXXXX4F`** (matches `PanTest.java:16`).
   - `BLRA12345B`: first 3 = `BLR`, followed by `XXXXXXX` → **`BLRXXXXXXX`**.
2. **Concurrent patch conflict-path overlap (`workspace/DraftService.java:290` – `:311`):**
   - Draft is at rev 0. Save A commits rev 1 with patch paths `/entered/employments/0/components/0/annualAmount` and `/filing/taxAtSource`.
   - Save B arrives with `If-Match: "rev-0"` and patch paths `/entered/employments/0` and `/filing/dueDate`.
   - `overlap("/entered/employments/0", "/entered/employments/0/components/0/annualAmount")` is `true` (`other.startsWith(one + "/")`); `overlap("/filing/dueDate", …)` is `false` for both rev-1 paths.
   - Answer: HTTP **409**, `ETag: "rev-1"`, message `"This draft has moved on to revision 1"`, `conflictingPaths = ["/entered/employments/0"]`.
3. **Salary workbook preview (`workspace/importing/SalaryImportService.java:72` – `:100`, `:195` – `:212`):**
   - Header: `Component | Annual Amount | Monthly Amount`.
   - Row 2: `Basic Pay | (blank) | 1,00,000` → strips commas (`100000`), monthly × 12 = **`1200000`** (`fromMonthly = true`), matched.
   - Row 3: `HRA | 4,80,000 | 40,000` → annual column wins → **`480000`** (`fromMonthly = false`), matched.
   - Row 4: `Special Bonus | 50,000 | (blank)` → no component named `special bonus` → `returned` with `annualAmount = 50000`.
   - `matchedTotal` = 12,00,000 + 4,80,000 = **`16,80,000`**.
4. **MoneyBridge canonical-paise guard (`portfolio/MoneyBridge.java:26` – `:37`):**
   - `145.38` → `BigDecimal.valueOf(145.38)` has scale 2 (`≤ 2`) → `Money.ofExact(145.38)`.
   - `145.37999999999997` → scale 14 (`> 2`) → refused with `IllegalArgumentException` rather than silently rounded.
5. **Forecast identity (`compute/DraftForecastService.java:62` – `:75`):**
   - T13-1 bill `87,750`, deferment interest `228`, `byEmployer = 75,000`, `otherCredits = 0`, `finalAmount` rounded to nearest ₹10 (`87,750 + 228 − 75,000 = 12,978` → `12,980`):
     `liability = 87,978`, `unrounded = 12,978`, `rounding = 12,980 − 12,978 = +2`, `net = 12,980`, `settlement = PAYABLE_NOW`.
     Check: `87,978 − 75,000 − 0 + 2 = 12,980` (`DraftForecastServiceTest`).
6. **Inference, L3 (`documents/parser/Inference.java:52` – `:75`):**
   - Form No. 130 prints row 3 = 1(d) − 2(f) (`src/main/resources/rulepacks/timeline/forms/certificates/FORM_130.json:884` – `:897`).
   - Read: 1(d) `5,00,000` and 2(f) `50,000`; row 3 printed nothing. Balance over the known cells: 0 − (+1 × 5,00,000) − (−1 × 50,000) = −4,50,000; the target is the unknown cell, so row 3 = −balance = **`4,50,000`**, confidence 0.80, no text, the note `"Inferred partC.annexureI.row3 from the sum printed for partC.annexureI.row3"` (matches `InferenceTest.java:50` – `:60`).
   - Read: 1(d) `5,00,000` and row 3 `4,50,000`; 2(f) blank. Balance = 4,50,000 − 5,00,000 = −50,000; 2(f)'s sign is −1, so 2(f) = −1 × −50,000 = **`50,000`** (`InferenceTest.java:64` – `:69`).
7. **L2 amounts (`documents/parser/CellReading.java:24` – `:25`, `:34` – `:47`):** `12,00,000.00` matches the Indian grouping (`12`, `,00`, `,000`, `.00`) → **1200000.00**; `1,200,000` the Western → **1200000**; `12,0000` matches neither (after `12,00` a group of three is needed, and `12,000` leaves a `0`) → not read, its text kept, `PARTIAL`.
8. **Reconciliation, T8-1 (`ReconciliationGoldenTest.java:125` – `:144`):**
   - Two certificates, A (1-4-2026 – 30-9-2026) and B (1-10-2026 – 31-3-2027), each with a Part C, 1(e) nil, 4(b) `75,000`, Part B's total tax deducted `0`, row A "No".
   - Mode: 2 Part Cs on 2 certificates → `PER_EMPLOYER` (`documents/assembly/EmployerAssembly.java:47` – `:49`). Standard deductions 75,000 + 75,000 = 1,50,000, above one year's `75,000` (the test's hand working, 21,00,000 − 75,000 = 20,25,000) → `STANDARD_DEDUCTION_TWICE`. B, the later by period, prints 1(e) nil → `PREVIOUS_SALARY_UNDECLARED` (`documents/reconcile/Reconciliation.java:120` – `:145`).
   - Part B's Total line, summed over both: 0 + 0 = 0, against the bill `2,14,500` → difference **`−2,14,500`**, beyond ₹10, so it takes both employer errors (`:178` – `:181`) → **`MATERIAL_DIFFERENCE`** (`:206` – `:214`), as the test asserts.
9. **Reconciliation, T8-2 (`ReconciliationGoldenTest.java:147` – `:170`):**
   - One certificate under the old regime; row 11 (Deductible Amount) prints `1,50,000`; the computation's Chapter VIII is `60,000`; row 12 prints `10,00,000` against the computed total income `10,90,000`.
   - Row 11: +90,000, beyond ₹10 and higher → `whenHigher` = `DECLARED_NOT_PROVEN` (`src/main/resources/rulepacks/timeline/forms/certificates/FORM_130.json:1498` – `:1502`), an `EXPECTED` reason.
   - Row 12: −90,000, no reason of its own. Row A "Yes" leaves the year's default regime, as computed, so the regime does not differ; no capital gains → it takes the reason above, `DECLARED_NOT_PROVEN` (`documents/reconcile/Reconciliation.java:178` – `:199`).
   - Every differing line explained by `EXPECTED` reasons → **`MINOR_DIFFERENCE`**, as the test asserts.
10. **Gazette watch, one run (`gazette/GazetteWatch.java:58` – `:79`; `misses-to-stop` 20):**
    - Cursor `2026/277961`, clock in 2026. The run asks for 277962: found, so it is matched and the cursor moves to `2026/277962`. Then 277963 – 277982 are 20 misses in a row; the clock's year (2026) is not later than the folder's, so it stops with the cursor at `2026/277962`.
    - The same, clock in 2027. After the 20th miss it rolls once: year `2027`, number reset to the cursor's `277962` and then advanced, so it asks for `2027/277963` next. A further 20 misses stop it, since it has rolled already. The cursor moves to the 2027 folder only when a copy there is found.

The retention and erasure dates are worked by hand in §11 (W-137, W-235).

## 6. Configuration

Properties read by the module, set once in `application.yaml` or a file it imports (W-441); staging and prod change only what is noted:

| Property / constant | Shipped value | Where |
|---|---|---|
| `spring.servlet.multipart.max-file-size` / `max-request-size` | `21MB` / `22MB` | `src/main/resources/application.yaml:24` – `:27` |
| `spring.jackson.deserialization.fail-on-unknown-properties` | `true` | `src/main/resources/application.yaml:34` – `:38` |
| `spring.data.web.pageable.*` (`serialization-mode` / `default-page-size` / `max-page-size`) | `via-dto` / `50` / `200` (applies to `GET …/drafts/{draftId}/revisions`) | `src/main/resources/application.yaml:41` – `:46` |
| `app.tax.documents.isolation.*` (`heap-mebibytes` / `cpu-seconds` / `upload-read-budget` / `max-reply-bytes`) | `256` / `30` / `PT10S` / `16777216` (shared by `SalaryImportConfig`) | `application.yaml:106` – `:111`; `workspace/importing/SalaryImportConfig.java:13` – `:15` |
| `SalaryImportService.MAX_BYTES` | `1_048_576` (1 MiB, Java constant) | `workspace/importing/SalaryImportService.java:49` |
| `SalaryStructureWorkbook.MAX_ROWS` | `200` (Java constant) | `workspace/importing/SalaryStructureWorkbook.java:34` |
| `DraftSaveRetry.ON_COLLISION` | `maxRetries=5`, `delay=20ms`, `multiplier=2`, `maxDelay=500ms`, `jitter=10ms` | `workspace/DraftSaveRetry.java:33` – `:40` |
| `app.tax.optimiser.exhaustive-breadth` | `6` (must be `≥ 1`) | `application.yaml:87` – `:89`; `compute/OptimiserSettings.java:14` – `:22` |
| `data/tax-planning/hr-support.json` | 23 component/fund `HrSupportLikelihood` entries (loaded at startup) | `src/main/resources/data/tax-planning/hr-support.json:1` – `:28`; `compute/HrSupportTable.java:26` |
| `templates/taxplanning/computation-report.html` + `fonts/NotoSans-{Regular,Bold}.ttf` | PDF report template and embedded rupee-capable fonts | `compute/ComputationReportService.java:38`, `:136` – `:142` |
| `DraftCompletenessService.SURFACED` | `5` (top surfaced items, Java constant) | `compute/DraftCompletenessService.java:29` |
| `app.tax.documents.enabled` | `false` in every profile: the five documents routes and part two's reconciliation answer 503 | `application.yaml:103` – `:104` |
| `app.tax.documents.max-bytes` / `max-pages` | `20971520` (20 MiB) / `50` | `application.yaml:96` – `:98`; `documents/store/DocumentSettings.java:19` – `:21` |
| `app.tax.documents.orphan-after` / `parse-budget` | `P1D` / `PT30S` (read by part four's jobs and by the words read) | `application.yaml:99` – `:102` |
| `app.tax.documents.scan.*` (`enabled` / `host` / `port` / `timeout`) | `true` in `application.yaml`, **`false` in staging and prod** (D-769) / `${CLAMD_HOST:localhost}` / `3310` / `PT60S` | `application.yaml:112` – `:119`; `application-staging.yaml` and `application-prod.yaml` `:7`; `documents/store/DocumentSettings.java:30` |
| `app.tax.jobs.enabled` | `false` in every profile (W-336): nothing is scheduled, and the owner runs a job through `POST /api/v1/admin/tax/jobs/{name}/run` | `application.yaml:64` – `:67` |
| `app.tax.jobs.*-cron` | `auto-archive` `0 0 3 * * SUN`; `retention-purge` `0 0 4 1 * *`; `parse-documents` `0 * * * * *`; `account-erasure` `0 30 4 * * *`; `log-retention` `0 45 4 * * *`; `gazette-watch` `0 0 5 * * *` (the staleness sweep runs at start) | `application.yaml:68` – `:76` |
| `app.tax.gazette-watch.*` | `enabled` `false`; `base-url` `https://egazette.gov.in/WriteReadData`; `user-agent` `WealthLens-GazetteWatch/1.0`; `timeout` `10s`; `pause` `1s`; `max-numbers-per-run` `400`; `misses-to-stop` `20`; `max-document-size` `40MB`; `lead-when-any` `["central board of direct taxes"]`; `lead-when-all` `["income-tax act", "department of revenue"]` | `application.yaml:77` – `:86`; the lead words `data/tax-planning/gazette-leads.yaml:7` – `:8`; `gazette/GazetteWatchSettings.java:23` – `:26` |
| `app.tax.retention.*` | `archive-after` `P18M`; `purge-archived-after` `P12M`; `third-party-after` `P2Y` | `application.yaml:90` – `:94`; `jobs/RetentionPeriods.java:13` – `:14` |
| `app.privacy.erasure-hold` (the shared module's, read here) | `P1Y` | `data/privacy/privacy-notice.yaml:35` |
| Job leases (Java constants) | `auto-archive` 30 min, `retention-purge` 1 h, `parse-documents` 10 min, `account-erasure` 1 h, `log-retention` 1 h, `staleness-sweep` 30 min, `gazette-watch` 60 min | `jobs/AutoArchive.java:37` – `:39`; `jobs/RetentionPurge.java:53` – `:55`; `jobs/ParseDocuments.java:58` – `:60`; `jobs/AccountErasure.java:30` – `:32`; `jobs/LogErasure.java:36` – `:38`; `jobs/StalenessSweep.java:56` – `:58`; `gazette/GazetteWatch.java:45` – `:47` |
| Parser constants | label 0.95, read 0.90, inferred 0.80, contradicted 0.50; `COLUMN_GAP` 12 pt; reconciliation `ROUNDING` ₹10; `Form130Parser` id `form-130`, version `4` | `documents/parser/CertificateReading.java:37` – `:39`; `documents/parser/Inference.java:23`; `documents/parser/Contradictions.java:33`; `documents/parser/LabelMatch.java:20`; `documents/reconcile/Reconciliation.java:29`; `documents/parser/Form130Parser.java:29` – `:36` |

## 7. Tests

### Part one (0 plan or review citations)

**Unit tests** (`src/test/java/com/thiru/wealthlens/tax/planning/`):
- `profile/PanTest` (2): PAN masking (`ABCXXXXX4F`) and malformed PAN refusals without echoing the value.
- `workspace/JsonPatchApplierTest` (3): RFC 6902 `add`/`remove`/`replace`, array append `-`, invalid ops and out-of-range refusals.
- `workspace/EnteredFactsBindingTest` (9): strict `DraftInputsMapper` binding to `EnteredFacts` and `FairMarketValueBasis` subtypes.
- `workspace/DeclarationsBindingTest` (5): `/filing/declarations` JSON round-trip (`YesNo`, `Amount`) and key deserialisation.
- `workspace/DraftFilingTest` (5): `/filing/ofWhichByEmployer` bounds against `/filing/taxAtSource`.
- `workspace/EvidenceHeldTest` (8) and `workspace/ChapterViiiEvidenceTest` (5): positional length matching, bounds against entered facts, and missing-entry refusals.
- `workspace/DraftSaveRetryTest` (4): retry on `DataIntegrityViolationException`, immediate propagation of non-collision failures, exhaustion to `conflictAfterRace`.
- `workspace/importing/SalaryStructureWorkbookTest` (6) + fixture helper `Workbooks`: child-process POI reading, headers, formulas, blank rows, `MAX_ROWS` refusal.
- `workspace/importing/SalaryImportServiceTest` (12): real child-process preview and apply, monthly annualisation, returned rows, decision checks, duplicate-component refusal.

**Integration tests** (`src/test/java/com/thiru/wealthlens/integration/`):
- `TaxProfileIntegrationTest` (13): profile and all five reference CRUD routes over HTTP + PostgreSQL (W-337f), ownership isolation, PAN/TAN masking, unique PAN/TAN digests, one profile per account holder, access log writes.
- `DraftIntegrationTest` (40): workspaces, draft CRUD, `ETag`/`If-Match` concurrency and conflict paths, revision pagination and replay, status transitions, `RegimeElectionHistory`, declarations, evidence and third-party checks.
- `SalaryImportIntegrationTest` (7): multipart preview and apply over HTTP, `If-Match` conflict, duplicate workbook SHA-256 refusal, `WorkbookImport` on the revision.
- `RetiredSalaryFlowIntegrationTest` (2): confirms the retired `/tax-planning/**` paths answer 404.
- `StoredActorEncryptionIntegrationTest` (3): confirms stored actor fields (`changed_by`, `audit_metadata`) are encrypted.

### Part two (6 plan citations re-homed by W-357b10b; `plans/W-088g9.md` deleted)

**Unit tests** (`src/test/java/com/thiru/wealthlens/tax/planning/`):
- `portfolio/` (8 classes, 48 tests): `MoneyBridgeTest` (6), `CapitalGainsAdapterTest` (10), `CapitalGainsNettingTest` (1), `ChargeCatalogueCoverageTest` (2), `LandOrBuildingCapTest` (12; cites §11 W-088g), `LandOrBuildingCapitalGainsTest` (6; cites §11 W-088g2), `LandSaleNoticeTest` (5), `PropertySaleCapitalGainsTest` (7; cites §11 W-088g9).
- `compute/` (25 classes, 107 tests): `ClaimDeadlineCalendarTest` (1), `ComputationReportServiceTest` (8), `ComputedTaxJsonTest` (3), `DraftBandTest` (3), `DraftCalendarBenchmarkTest` (1), `DraftCalendarServiceTest` (13; cites `taxengine.md` §11 W-089), `DraftClaimIntegrityServiceTest` (11), `DraftClaimsServiceTest` (4), `DraftCompletenessBenchmarkTest` (1), `DraftCompletenessServiceTest` (2), `DraftDocumentChecklistServiceTest` (8), `DraftFirstFigureServiceTest` (2), `DraftForecastServiceTest` (6; cites `taxengine.md` §11 W-089), `DraftOnboardingServiceTest` (4), `DraftOptimisationRequestTest` (8), `DraftOptimisationTest` (1), `ForbiddenWordingTest` (2), `HeldAssetsViewServiceTest` (4), `HeldAssetsWorkbookTest` (1), `HrSupportCoverageTest` (1), `HrSupportTableTest` (8), `NotIncludedWaitsTest` (2), `OptimiserSettingsTest` (5), `StoredComputationReadTest` (1), `T12ClaimIntegrityPanelTest` (6).

**Integration tests** (`src/test/java/com/thiru/wealthlens/integration/`):
- `DraftComputationIntegrationTest` (62; cites `taxengine.md` §11 W-089), `ComputationReportIntegrationTest` (6), `HeldAssetsIntegrationTest` (5), `DraftReconciliationIntegrationTest` (5).

### Part three (0 plan or review citations)

**Unit tests** (`src/test/java/com/thiru/wealthlens/tax/planning/documents/`; counts are methods annotated `@Test` or `@ParameterizedTest`):
- `ingest/` (4 classes, 28): `DocumentConfirmationTest` (4), `ExtractedFieldTest` (10), `IngestedDocumentTest` (5), `ParseAttemptTest` (9): each value refusing an impossible state.
- `parser/` (11 classes, 107): `CellReadingTest` (8), `ContradictionsTest` (20), `DocumentContentTest` (3), `DocumentParsersTest` (4), `Form130ParserTest` (24, PDFs rendered by `CertificateFixture` / `TableFixture`), `HeadingMatchTest` (5), `InferenceTest` (8), `IsolatedPdfReadTest` (12: real child reads, and hanging, flooding, failing, garbage, spinning, network and environment children), `LabelMatchTest` (1), `ProcessProtectionTest` (2, the Linux case skipped elsewhere), `TableReadingTest` (14).
- `assembly/EmployerAssemblyTest` (8), `reconcile/ReconciliationTest` (15), `reconcile/ReconciliationGoldenTest` (5: `DR 08` T8-1 – T8-4 and T8-6 against real engine runs).
- `store/` (3 classes, 21): `DocumentBytesTest` (7), `MalwareScanTest` (9), `ReadingJsonTest` (5).

**Integration tests** (`src/test/java/com/thiru/wealthlens/integration/`):
- `DocumentIntegrationTest` (11): upload once and again for the same bytes, a year or form refused, malware found, a scanner closing without answering (503), another account's profile and document, waiting then read, confirmation with a corrected row, another person's PAN, a correction that does not read, erasure removing the readings.
- `DocumentScanOffIntegrationTest` (1): the scan off stores the upload unscanned without calling the scanner.

### Part four (2 plan citations re-homed by W-357b10d; `plans/W-137.md`, `plans/W-235.md` deleted)

**Unit tests** (`src/test/java/com/thiru/wealthlens/tax/planning/`):
- `jobs/TaxJobDirectoryTest` (5): a job run by name through the runner, a held lease, an unknown name, the Gazette watch off and on.
- `gazette/GazetteMatcherTest` (9, through the child): the Finance Act's page naming the Board, the Rules' English notification, a CBDT amendment of section 10, a Revenue notice naming only a Finance Act, a health-ministry notification, non-PDF bytes and a truncated PDF.
- `protection/PanLogMaskTest` (3): the shipped log configuration writes a PAN masked, in messages and stack traces.

**Integration tests** (`src/test/java/com/thiru/wealthlens/integration/`):
- `TaxJobsIntegrationTest` (21; cites §11 W-137): auto-archive, the retention purge of archived, acted-on and pack-less drafts, documents and orphan bytes, leases, third-party retention and the staleness sweep.
- `TaxErasureIntegrationTest` (5; cites §11 W-235): the receipt and hold, the PAN registered again, the purge erasing everything under the profile and nothing else, auto-archive leaving a held profile alone.
- `ParseDocumentsIntegrationTest` (6), `GazetteWatchIntegrationTest` (7), `GazetteWatchEndpointIntegrationTest` (3), `TaxJobEndpointIntegrationTest` (3).
- Whole-account erasure is exercised through the shared module's `AccountErasureIntegrationTest` (8) and `ErasureReapplicationIntegrationTest` (9).

## 8. Known gaps (W-395 – W-398)

**Boundary, profiles, workspaces, drafts and salary import (W-395):**
1. *Done by W-395b (D-1125):* the route reads `NewDraftRequest(label)`, so an unknown field is refused. Before: **`POST /api/v1/me/tax/profiles/{profileId}/workspaces/{taxYear}/drafts` took `Map<String, String>`** (`workspace/controller/DraftController.java:56` – `:58`). Because it binds a map rather than a typed request record, `spring.jackson.deserialization.fail-on-unknown-properties` is bypassed (extra keys beside `label` are silently dropped) and `@Valid` validates nothing.
2. *Done by W-395a (D-1124):* a `regimeCode` the draft's year's pack does not offer is refused (`TaxLaw.regimes`), as is one sent with any status but `ACTED_ON`. Before: **`regimeCode` on `POST /api/v1/me/tax/drafts/{draftId}/status` was never validated** (`workspace/DraftService.java:249` – `:268`; `workspace/DraftStatusRequest.java:4`). When `status` is `ACTED_ON`, any non-null string — including blank text or a code no shipped pack defines — is stored on `FilingDraft.regimeElection` and persisted into `tax_regime_election_history`.
3. *Done by W-395a (D-1124):* `SalaryImportController` validates its decisions part (and `RequestValidationTest` checks JSON parts); a missing status is refused as "A status change needs a status"; the six profile records keep their one check each in `applyTo`, pinned by `ProfileRequestRefusalsTest`. Before: **constraint-free request records and missing `@Valid` on `SalaryImportDecisions`:** `SalaryImportController.java:41` omits `@Valid` on `@RequestPart("decisions") SalaryImportDecisions decisions`, and the seven profile and draft-status request records (`TaxpayerProfileRequest`, `FamilyMemberRequest`, `EmployerRequest`, `LandlordRequest`, `LenderRequest`, `BankAccountRequest`, `DraftStatusRequest`) carry no Bean Validation annotations even though their controllers annotate them `@Valid` (validation instead happens in `applyTo` / `changeStatus`).
4. *Fixed by W-395d (D-1146):* only `tax_employers_tan_idx`'s refusal is answered as a taken TAN; any other integrity failure is rethrown. **Shared `DuplicateKeyException` message on all five reference writes** (`profile/TaxProfileReferenceService.java:158` – `:164`): `save(...)` translates every `DuplicateKeyException` to `"This profile already holds an employer with that TAN"`, even for family members, landlords, lenders and bank accounts.
5. *Done by W-395b (D-1125)*, both corrected. **Untrue Javadoc:**
   - `profile/controller/TaxProfileController.java:19` and `profile/controller/TaxProfileReferenceController.java:27` still cite `UserValidator` and "the path's email", both removed in W-358a / W-358c1.
   - `workspace/FilingDraft.java:20` says "`inputsJson` is `EnteredFacts` as JSON text", whereas it stores `DraftInputs` (`workspace/DraftInputs.java:30` – `:31`).
6. *Closed by record by W-395f (D-1158):* not a duplicate — `EmployerType` is the employer as a profile records it, `EmployerKind` the fact the s.16(ii) rule reads on a draft; whether a PSU pays "salary from the Government" is a reading of the law, so no Java maps one to the other. `EmployerKind`'s Javadoc corrected. **`enums/EmployerType` duplicates `tax.engine.input.EmployerKind`:** `enums/EmployerType.java:3` – `:7` (`GOVT`, `PSU`, `PRIVATE`) is the legacy form still stored on `tax_employers.type` and served by `EmployerRequest` / `EmployerResponse` (`tax/engine/input/EmployerKind.java:7`).
7. *Fixed by W-395e (D-1149):* 25 requests added (`Tax Profile/`). **25 of part one's 31 routes have no `api-collection` request** (only `POST …/profiles`, `POST …/drafts`, `GET …/declarations/{taxYear}`, `PATCH …/drafts/{draftId}`, and the two `salary-import` routes exist under `api-collection/Tax Profile/`).
8. *Done by W-395c (D-1134):* `tax/planning/V22__tax_erasure_and_access_log_indexes.sql` adds `tax_profile_erasures_open_profile_idx` (`(profile_id) WHERE erased_at IS NULL`), `tax_profile_erasures_erased_at_idx` (`(erased_at)`), `tax_profile_erasures_open_requested_at_idx` (`(requested_at) WHERE erased_at IS NULL`) and `tax_profile_erasures_email_idx` (`(email)`), covering every `ProfileErasureRepository` query (`profile/ProfileErasureRepository.java:9` – `:24`), pinned by `FlywaySchemaBaselineIntegrationTest`; `TaxProfileIndexInitializer` went with the PostgreSQL move. Before: **`tax_profile_erasures` had no secondary index.**

**Assembly, portfolio bridge, computation, advisory views and report (W-396):**
9. *Done by W-396a (D-1128):* the two routes read `DraftComputeRequest` and `ItrFormRequest`, so an unknown field is refused by name. Before: **`POST /api/v1/me/tax/drafts/{draftId}/compute` and `POST /api/v1/me/tax/drafts/{draftId}/itr-form` took `Map<String, String>`** (`compute/controller/DraftComputationController.java:70` – `:74`, `:127` – `:131`), bypassing `fail-on-unknown-properties` and leaving `@Valid` empty (same shape as gap 1).
10. *Not so (W-396a, D-1128):* `computations` is `@Transactional` (read-write), `TaxAccessLog.record` refuses a read-only transaction rather than lose a record, and `ComputationReportIntegrationTest` asserts the reads; only its stacked Javadoc was wrong, now one block. The audit read: **`DraftComputationService.computations(...)` is `@Transactional(readOnly = true)` while writing access logs** (`compute/DraftComputationService.java:194`, `:199` – `:213`): `listing(...)` writes `taxAccessLog.record(...)` (`:210`) inside a read-only transaction.
11. *Done by W-396a (D-1128):* `DraftOptimisationRequest`'s three required fields are `@NotNull`, so a missing one is named (its constructor's refusal ran while the body was read and answered "The request body could not be read"); `DraftFirstFigureRequest` keeps the service's sentences, pinned by `DraftIntegrationTest`. Before: **constraint-free request records:** `DraftFirstFigureRequest` (`compute/DraftFirstFigureRequest.java:13`) and `DraftOptimisationRequest` (`compute/DraftOptimisationRequest.java:30` – `:32`) carry no Jakarta Bean Validation constraints though `DraftComputationController` annotates both `@Valid` (`:78`, `:135`).
12. *Done by W-396e (D-1162):* the eleven sites that read the draft hand that read to `assemble(email, owned, …)`; the second read had issued no query (one transaction, `findById` is `EntityManager.find`), only a second parse of the inputs and a third ownership check. Before: **Repeated draft/profile reads per advisory request:** eight services (`DraftForecastService.java:44` – `:47`, `DraftCalendarService.java:49` – `:51`, `DraftClaimIntegrityService.java:59` – `:61`, `DraftClaimsService.java:51` – `:53`, `DraftCompletenessService.java:49` – `:51`, `DraftDocumentChecklistService.java:58` – `:60`, `DraftOnboardingService.java:50` – `:52`, `DraftReconciliationService.java:67`, `:81`) call `draftService.ownedDraft` and then immediately call `assembler.assemble`, which calls `draftService.ownedDraft` and `taxProfileService.owned` again.
13. *Fixed by W-396c (D-1145):* the view reads its year on the year's last day. **`CapitalGainsViewService.view` pins `readOn` to 1 September (`year.startsOn().plusMonths(5)`)** (`compute/CapitalGainsViewService.java:42`), rather than reading the clock or the year's end, so a mid-year law change after 1 September in that year would be evaluated at 1 September.
14. *Fixed by W-396d (D-1150):* "Read a Computation by Receipt". **One route in part two has no `api-collection` request:** `GET /api/v1/me/tax/computations/{receipt}` (`compute/controller/DraftComputationController.java:145` – `:148`).
15. **Stale / stacked Javadoc and wording:**
    - *Done by W-396a (D-1128).* `compute/DraftComputationService.java:188` – `:198` had two stacked Javadoc blocks separated by `@Transactional`.
    - *Done by W-396b (D-1131).* `compute/DraftCalendar.java:48` said `"80D and own NPS are W-114c"` (W-114c and W-114d are done).
    - *Done by W-396b (D-1131).* `compute/DraftComputation.java:60` – `:62` said `"the audit's created-at is never filled for an entity whose id is set before saving"` (`CreatedWithId` / `newlyCreated` now marks it new, `:70` – `:78`).
    - *Done by W-447 (D-1135):* `compute/DraftClaimsService.java:35` now uses year-neutral wording matching `content/claim-catalogue.json` (`"No employer certificate is compared here: each claim says what its absence from your employer's certificate of tax deducted would mean"`). Audit found `claim-catalogue.json` prose already year-neutral (`:892`, `:906`; only the public JSON key `ifMissingFromForm16` and compile-stripped `_sources` mention Form 16) and `SALARY_17_1` / `SALARY_17_3` used only by TY 2025-26 ITR-1/ITR-2 (where Form 16 is accurate), so no pack relock was needed.

**Documents and isolation (W-397):**
16. *Fixed by W-397a (D-1084).* `DocumentController`'s Javadoc cited `UserValidator` and "the path's email"; it now says the user is the token's (`@CallerEmail`).
17. *Fixed by W-397c (D-1144):* a year whose certificates carry no Part C is `WITHOUT_PART_C`, answered in its own words. **One certificate without a Part C is read as a `MIXED` year** (`documents/assembly/EmployerAssembly.java:47` – `:49`: 0 Part Cs is neither 1 among several nor every certificate). Reconciliation then answers `CANNOT_COMPARE` with `"Some employers issued Part C and some did not, …"` (`documents/reconcile/Reconciliation.java:32` – `:33`, `:51` – `:53`), a sentence about several employers, for one. `EmployerAssemblyTest`'s only `MIXED` case has three certificates (`:116` – `:126`).
18. *Done by W-397b (D-1129):* a confirmation without `attemptId` is refused as "A confirmation needs the attemptId of the reading it confirms". Before: **`ConfirmationRequest` carries no Bean Validation constraints** though `DocumentController.java:44` annotates it `@Valid`. A body without `attemptId` answers `"Only the latest reading of this document can be confirmed"` (`documents/DocumentService.java:108` – `:109`) rather than naming the missing field.
19. *Done by W-397b (D-1129):* the message is "No parser reads X", in `DocumentService` and `DocumentParsers`. Before: **"No parser reads FORM_16 yet"** (`documents/DocumentService.java:73` – `:74`): `DocumentType` keeps `FORM_16`, `FORM_122` and `FORM_123` (`documents/ingest/DocumentType.java:7` – `:19`), none with a parser. "yet" promises a Form 16 parser that D-748 / D-749 ruled out.
20. *Fixed by W-397d (D-1159):* all imported, with `StoredDocumentRepository`'s `java.util.Optional` (an eighth), and `DAY` moved to the fields. **Inline fully qualified names:** `java.util.Map` / `java.util.Set` (`documents/DocumentService.java:117`, `:124`), `java.util.function.Function` (`documents/assembly/EmployerAssembly.java:61`), `java.time.format.DateTimeFormatter` declared after the methods that use it (`documents/parser/Contradictions.java:127`), `java.util.Comparator` / `java.util.stream.Collectors` (`:153`, `:159`), `java.util.TreeMap` (`documents/parser/CertificateReading.java:243`), where every other class imports.

**Protection, erasure, jobs and the Gazette watch (W-398):**
21. *Fixed by W-398a (D-1085).* `ErasureController`'s Javadoc, as gap 16.
22. *Done by W-398d (D-1134):* `tax_access_log_principal_idx` (`(principal)`) already existed from `V5__taxplanning.sql:75` (covering `TaxAccountErasure.java:52`); `tax/planning/V22__tax_erasure_and_access_log_indexes.sql` adds `tax_access_log_subject_id_idx` (`(subject_id)`, `ProfileRemoval.java:63`) and `tax_access_log_read_at_idx` (`(read_at)`, `LogErasure.java:41`), pinned by `FlywaySchemaBaselineIntegrationTest`. Before: **`tax_access_log` lacked indexes on `subject_id` and `read_at`.**
23. *Done by W-398c (D-1133):* `GazetteMatcher.open` and `text` wrap `IOException` and iText's `ExceptionConverter` into `UncheckedIOException` (`gazette/GazetteMatcher.java:105` – `:127`); `GazetteWatch.record` catches it, logs a `WARN`, records a page-0 lead noted `"not a readable PDF; open it"`, and lets the cursor advance (`gazette/GazetteWatch.java:95` – `:98`), tested by `GazetteMatcherTest` and `GazetteWatchIntegrationTest`. Before: **one copy that is not a readable PDF stopped the Gazette watch for good.**
24. *Fixed by W-398f (D-1160):* `GazetteReadChild` reads the copy in the isolated child (limits measured on 271092 and 271439), and `ArchitectureTest.only_children_read_pdfs` refuses the PDF reader (PDFBox since W-670) anywhere else (probed). **Gazette copies are read by iText inside the application's own process** (`gazette/GazetteMatcher.java:54` – `:66`), where an upload's PDF is read only in part three's isolated child. The bytes come from a remote site.
25. *Done by W-398b (D-1130):* nothing to add — a missing field is refused as the body is read ("Field 'year' must be a whole number": the record's numbers cannot be null), and 0 or out of range by the service's sentences; `GazetteWatchEndpointIntegrationTest` pins both. The audit read: **`GazetteCursorRequest` carries no Bean Validation constraints** though `GazetteWatchController.java:38` annotates it `@Valid`; the checks are in `GazetteWatchService.seed` (`:42` – `:49`).
26. *Fixed by W-398e (D-1151):* two requests in `Tax Admin/`. **No `api-collection` request** for `GET /api/v1/admin/tax/gazette-leads` or `PUT /api/v1/admin/tax/gazette-cursor` (grep finds "gazette" only in `Tax Admin/Run a tax job.yml`).
27. *Fixed by W-398a (D-1085).* `StalenessSweep`'s comparator Javadoc no longer claims the audit's creation time is never filled; the order's reason stands on its own.

## 9. Not covered here

- **Whole-account erasure, the privacy notice, log retention and `AccountErasureService`:** `docs/modules/privacy.md`; this module holds only `TaxAccountErasure`, the tax part of it.
- **Tax rules, nodes, inputs, rule packs, filing forms and optimiser:** `docs/modules/taxengine.md`.
- **Portfolio lots, trade outcomes and capital-gains summary:** `docs/modules/portfolio.md`.
- **Zones, `@CallerEmail`, `ProblemDetail`, `EncryptedField` / `SearchableIdentifier`:** `docs/modules/shared.md`.
- **Sign-in, tokens and roles:** `docs/modules/auth.md`.

## 11. Hand-worked figures the tests cite

Moved verbatim from the plans cited by `tax.planning`'s tests (W-357b10b, C1a; same convention as `docs/modules/taxengine.md` §11). `W-089`'s T13-1 working already lives in `docs/modules/taxengine.md` §11 (W-089), where `DraftCalendarServiceTest`, `DraftForecastServiceTest` and `DraftComputationIntegrationTest` now point. `plans/W-088g9.md` had no other non-history citation and was deleted (readable at `1f5fce4b`); `plans/W-088g.md` (tag `docs-history-m3`), `plans/W-088g2.md` (tag `docs-history-m3`) and `plans/W-089.md` (tag `docs-history-m3`) stay while other kept plans (`W-088g1/g2/g4/g5`, `W-112b`) still cite them. W-357b10d moved `W-137`'s and `W-235`'s hand-worked tests here and deleted both plans (readable at `d8ef2aad`).

### W-088g — land or building acquired before 23-7-2024

Cited by `tax/planning/portfolio/LandOrBuildingCapTest.java`.

#### The numbers I will use, and where each comes from

| Number | Value | Source |
|---|---|---|
| the rate on the gain | 12.5 % | 2025 s.197(1)(b) (Gazette `265620`, p.221); 1961 s.112(1)(a)(ii)(B) as substituted (Gazette `256436`, pp.26–27) |
| the rate on indexed cost | 20 % | 2025 s.197(3) (p.221); 1961 s.112(1)(a) pre-2024 (thc `it1961`, p.462) and the substituted second proviso (p.26) |
| the acquisition date | before 23-7-2024 | both, as above |
| the floor of the divisor | tax year 2001-02 | 2025 s.72(8)(b) (p.118); 1961 s.48 Explanation (iii) (p.273) |
| CII 2001-02 … 2026-27 | 100, 105, 109, 113, 117, 122, 129, 137, 148, 167, 184, 200, 220, 240, 254, 264, 272, 280, 289, 301, 317, 331, 348, 363, 376, 384 | `sources/2026-10-31-cost-inflation-index.md`, six hashed Gazette copies (D-424) |
| the CII used by the goldens | 254 = 2015-16, 117 = 2005-06, 363 = 2024-25, 376 = 2025-26, 384 = 2026-27 | the same table |

Each of the five goldens is computed by hand as `cost × index(sale year) ÷ index(max(acquired year, 2001-02))`, rounded
once to paise; `A = gain × 12.5 %`, `B = indexed gain × 20 %`; the charge is the lesser. All five were re-derived this
session with `decimal` at half-up to paise, matching `Money.CALC` (12 significant digits, `HALF_UP`, `Money.java:33`) and
`Rate.of`'s single rounding (`Rate.java:44-46`). The harness gives ₹10,00,000 of other income, above the nil band ceiling
of the first-schedule table (₹2,50,000) and of the new regime's (₹4,00,000), so the s.197(2) shift is nil and the goldens
isolate the cap.

| # | TY | acquired | cost → consideration | the two measures | A (12.5 %) | B (20 %) | charged | what it proves |
|---|---|---|---|---|---|---|---|---|
| 1 | 2025 | 2015-06-01 | 40,00,000 → 1,00,00,000 (CII 254 → 376) | gain 60,00,000; indexed cost 59,21,259.84, indexed gain 40,78,740.16 | 7,50,000 | 8,15,748.03 | **7,50,000** | the cap is inert where indexation helps little — the W-088g2 golden's figure is unchanged |
| 2 | 2025 | 2005-06-01 | 10,00,000 → 40,00,000 (117 → 376) | gain 30,00,000; indexed cost 32,13,675.21, indexed gain 7,86,324.79 | 3,75,000 | 1,57,264.96 | **1,57,264.96** | the cap binds — today the engine charges 3,75,000 |
| 3 | 2026 | 2005-06-01 | 10,00,000 → 40,00,000 (117 → 384) | gain 30,00,000; indexed cost 32,82,051.28, indexed gain 7,17,948.72 | 3,75,000 | 1,43,589.74 | **1,43,589.74** | the same case in the second pack, with a different sale-year index |
| 4 | 2026 | 2024-07-22 | 10,00,000 → 11,00,000 (363 → 384) | gain 1,00,000; indexed cost 10,57,851.24, indexed gain 42,148.76 | 12,500 | 8,429.75 | **8,429.75** | one day before the date — qualifies |
| 5 | 2026 | 2024-07-23 | 10,00,000 → 11,00,000 | no measure; gain 1,00,000 | 12,500 | 20,000 | **12,500** | the day itself is not "before" — the cap cannot bind |
| 6 | 2025 | 2005-06-01, non-resident | 10,00,000 → 40,00,000 | no measure; gain 30,00,000 | 3,75,000 | 6,00,000 | **3,75,000** | s.197(3) is resident-only; the qualifier's conditions do the work |

### W-088g2 — a land or building capital asset

Cited by `tax/planning/portfolio/LandOrBuildingCapitalGainsTest.java`.

- through `portfolio`: a `trade_outcome` row with `AssetType.LAND_OR_BUILDING`, bought 1-6-2015 for 40,00,000, sold
  1-9-2025 for 1,00,00,000, **no charge breakdown** (so both STT sides read UNKNOWN), through
  `CapitalGainsSummaryService` → `CapitalGainsAdapter` → `CapitalGainsNode`: part `LONG_TERM_OTHER`, gain 60,00,000;
- through `TaxByBasisNode` with that head: one special-rate line naming `RATE-CG-LONG-OTHER` at 12.5 % — 7,50,000;
- a second row bought 10-1-2025, sold 1-9-2025 (7 months): part `SHORT_TERM_SLAB`, no special-rate line;
- boundary pair (D-425 deviation 1): 1-9-2023 → 1-9-2025 (exactly 24 calendar months → short-term, D-303) against
  1-8-2023 → 1-9-2025 (25 months → long-term).

### W-088g9 — a property entry of its own

Cited by `tax/planning/portfolio/PropertySaleCapitalGainsTest.java`.

#### Tests (figures by hand)

**Case A, long-term.** Bought 1-6-2015 for 40,00,000, with stamp duty 2,80,000, registration 40,000 and brokerage 40,000
(expenses 3,60,000). Sold 1-9-2025 for 1,00,00,000, with brokerage 1,00,000 and legal fee 20,000 (1,20,000).

```
Gain            1,00,00,000 − 1,20,000 − 40,00,000 − 3,60,000       = 55,20,000     (LONG_TERM_OTHER)
At 12.5 %       55,20,000 × 12.5 %                                  = 6,90,000.00
Indexed cost    43,60,000 × 376 ÷ 254                               = 64,54,173.23
Indexed gain    1,00,00,000 − 1,20,000 − 64,54,173.23               = 34,25,826.77
At 20 %         34,25,826.77 × 20 %                                 = 6,85,165.35
Tax charged     the lesser (s.197(3))                               = 6,85,165.35
```

**Case B, short-term.** Bought 10-1-2025 for 20,00,000 with stamp duty 1,00,000; sold 1-9-2025 for 25,00,000 with
brokerage 50,000. Gain 25,00,000 − 50,000 − 21,00,000 = **3,50,000**, in `SHORT_TERM_SLAB`.

### W-088g6 — the stamp-duty value as a land sale's consideration

Cited by `tax/planning/portfolio/StampDutyValueTest.java` and `tax/engine/rules/definition/DeemedConsiderationTest.java`.

#### Tests (figures by hand)

A plot bought 1-6-2015 for 40,00,000 and sold 1-9 of the tax year for 90,00,000, with no expenses. The tolerance is
110 % of the price (2025 s.78(1)(b); 1961 s.50C(1) third proviso as amended by FA 2020 s.27): 90,00,000 × 110 % =
**99,00,000**. "Does not exceed", so a value equal to it leaves the price.

| Stamp-duty value | Full value | Gain (`LONG_TERM_OTHER`) |
|---|---|---|
| 80,00,000 | 90,00,000 | 50,00,000 |
| 99,00,000 | 90,00,000 | 50,00,000 |
| 99,00,001 | 99,00,001 | 59,00,001 |
| 1,00,00,000 | 1,00,00,000 | 60,00,000 |

```
At 12.5 %       60,00,000 × 12.5 %                                  = 7,50,000.00
Indexed cost    40,00,000 × 376 ÷ 254                               = 59,21,259.84
Indexed gain    1,00,00,000 − 59,21,259.84                          = 40,78,740.16
At 20 %         40,78,740.16 × 20 %                                 = 8,15,748.03
Tax charged     the lesser (TY 2025-26)                             = 7,50,000.00   (on the price: 6,25,000)
```

**Two plots sold on one day.** Both bought 1-6-2015 for 40,00,000 and sold 1-9-2025, each with a value of 1,00,00,000.
Plot 7 for 90,00,000: beyond 99,00,000, so 1,00,00,000, gain 60,00,000. Plot 8 for 95,00,000: within 1,04,50,000, so
95,00,000, gain 55,00,000. Total **1,15,00,000**. In one bucket the sum, 1,85,00,000, would stand against one value and the
gain would be 1,05,00,000.

**A sale stored without a value.** Computed on its price, 90,00,000 − 40,00,000 = **50,00,000**, with an `ACTION_REQUIRED`
notice naming `CG-FULL-VALUE-STAMPDUTY`.

### W-088g7 — a land sale's cost of improvement

Cited by `tax/planning/portfolio/CostOfImprovementCapitalGainsTest.java` and `tax/engine/rules/definition/CostOfImprovementTest.java`.

#### Tests (figures by hand)

Cost Inflation Index as shipped in `RATE-CG-COST-INFLATION-INDEX`: 2001-02 100, 2005-06 117, 2015-16 254, 2018-19 280,
2025-26 376, 2026-27 384. An improvement counts when made on or after 1-4-2001 (2025 s.90(1)(b)(i); 1961 s.55(1)(b)(2)(i)),
and is indexed from the year it was made (2025 s.72(8)(c); 1961 s.48 Explanation (iv)). Each indexed figure is rounded to the
paisa on its own.

**Case A.** Bought 10-4-2015 for 40,00,000; improved 15-9-2018 for 10,00,000; sold 1-6 of the tax year for 90,00,000
(stamp-duty value 90,00,000).

```
Gain            90,00,000 − 40,00,000 − 10,00,000                     = 40,00,000.00   (without the improvement: 50,00,000)
TY 2025-26
At 12.5 %       40,00,000 × 12.5 %                                    =  5,00,000.00
Indexed cost    40,00,000 × 376 ÷ 254                                 = 59,21,259.84
Indexed impr.   10,00,000 × 376 ÷ 280                                 = 13,42,857.14
Indexed gain    90,00,000 − 59,21,259.84 − 13,42,857.14               = 17,35,883.02
At 20 %         17,35,883.02 × 20 %                                   =  3,47,176.60
Tax charged     the lesser                                            =  3,47,176.60   (without the improvement: 6,25,000)
TY 2026-27
Indexed cost    40,00,000 × 384 ÷ 254                                 = 60,47,244.09
Indexed impr.   10,00,000 × 384 ÷ 280                                 = 13,71,428.57
Indexed gain    90,00,000 − 60,47,244.09 − 13,71,428.57               = 15,81,327.34
```

**Case B — the floor.** Bought 1-5-1998 for 10,00,000; improved 1-6-1999 for 2,00,000 (before 1-4-2001: not deducted) and
1-7-2005 for 5,00,000; sold 1-6-2025 for 90,00,000.

```
Gain            90,00,000 − 10,00,000 − 5,00,000                      = 75,00,000.00
At 12.5 %       75,00,000 × 12.5 %                                    =  9,37,500.00
Indexed cost    10,00,000 × 376 ÷ 100   (floor year 2001-02)          = 37,60,000.00
Indexed impr.    5,00,000 × 376 ÷ 117                                 = 16,06,837.61
Indexed gain    90,00,000 − 37,60,000.00 − 16,06,837.61               = 36,33,162.39
At 20 %         36,33,162.39 × 20 %                                   =  7,26,632.48
Tax charged     the lesser (TY 2025-26)                               =  7,26,632.48
```

**At the floor.** The same plot bought 1998 for 10,00,000, improved once for 1,00,000, sold for 90,00,000: improved
31-3-2001, gain **80,00,000** (not deducted); improved 1-4-2001, gain **79,00,000** ("on or after").

### W-088g6b — a land sale's stamp-duty value on the date of the agreement

Cited by `tax/planning/portfolio/AgreementDateValueTest.java` and `tax/engine/rules/definition/DeemedConsiderationTest.java`.

#### Tests (figures by hand)

The stamp-duty value on the date of the agreement that fixed the price may be taken in place of the one on the
registration where the two dates differ and part of the price was paid on or before the agreement by account payee cheque
or draft, the electronic clearing system through a bank account, or an electronic mode the Rules list (2025 s.78(1)(a),
s.66(32), Rules 2026 r.48; 1961 s.50C(1) first and second provisos, Rules 1962 r.6ABBA). Entering the agreement is the
choice (D-1215 C1a); the 110 % tolerance applies to the value taken (C2a).

Every case is W-088g6's plot: bought 1-6-2015 for 40,00,000, sold 1-9 of the tax year for 90,00,000, its value on the
registration 1,00,00,000, so 110 % of the price is 99,00,000. Cost Inflation Index 2015-16 254, 2025-26 376: indexed cost
40,00,000 × 376 ÷ 254 = 59,21,259.84. The agreement is dated 10-5 with 5,00,000 paid that day unless stated.

```
Case                                   Value compared        Full value    Gain        12.5 %        20 % of indexed gain         Tax (TY 2025-26)
A  no agreement                        registration's 1,00,00,000  1,00,00,000  60,00,000   7,50,000.00   40,78,740.16 → 8,15,748.03   7,50,000.00
B  95,00,000, UPI                      95,00,000 ≤ 99,00,000  90,00,000    50,00,000   6,25,000.00   30,78,740.16 → 6,15,748.03   6,15,748.03
C  99,50,000, UPI                      99,50,000 > 99,00,000  99,50,000    59,50,000   7,43,750.00   40,28,740.16 → 8,05,748.03   7,43,750.00
D  95,00,000, CASH only                registration's         1,00,00,000  60,00,000                                              7,50,000.00 + notice
E  95,00,000, agreed on 1-9            registration's         1,00,00,000  60,00,000                                              7,50,000.00 + notice
F  95,00,000, UPI paid 11-5            registration's         1,00,00,000  60,00,000                                              7,50,000.00 + notice
G  95,00,000, CBDC                     TY 2025-26 registration's (r.6ABBA lists no CBDC): gain 60,00,000; TY 2026-27 95,00,000 (r.48(i)): gain 50,00,000
```

**Notices.** D, E, F and G in TY 2025-26 carry an ATTENTION notice on `CG-FULL-VALUE-STAMPDUTY` saying why the agreement's
value is not taken: "no part of the price was paid on or before that date …" or "the agreement and the registration are on
the same day". The figure stands on the registration's value. B's tax is the indexed limb, the lesser for land bought before
23-7-2024; the plan's 6,25,000 was the 12.5 % limb alone (D-1215).

### W-088g8 — a land sale's fair market value on 1-4-2001

Cited by `tax/planning/portfolio/FairMarketValueCapitalGainsTest.java` and `tax/engine/rules/definition/FairMarketValueOptionTest.java`.

#### Tests (figures by hand)

Cost Inflation Index as shipped in `RATE-CG-COST-INFLATION-INDEX`: 2001-02 100, 2025-26 376, 2026-27 384. A land or building
held before 1-4-2001 may take its fair market value on that date as its cost of acquisition, at the owner's option, no more
than its stamp-duty value then where one is available (2025 s.90(9)(a), (10); 1961 s.55(2)(b)(i) and the FA 2020 s.28
proviso). The value replaces the price and the purchase's stamp duty and registration, and is indexed from the floor year
2001-02 as the price was (D-1214).

Every case: bought 1-5-1998 for 10,00,000 with 50,000 stamp duty and 20,000 registration; sold 1-6 of the tax year for
90,00,000 (stamp-duty value 90,00,000); no sale charges.

```
Case        Cost taken                 Gain          Indexed cost                     Indexed gain    12.5 %        20 %         Tax (TY 2025-26)
None        10,00,000 + 70,000         79,30,000     10,70,000 × 376 ÷ 100 = 40,23,200  49,76,800    9,91,250.00   9,95,360.00   9,91,250.00
D           25,00,000 capped at        70,00,000     20,00,000 × 376 ÷ 100 = 75,20,000  14,80,000    8,75,000.00   2,96,000.00   2,96,000.00
            20,00,000
E           22,00,000 (no SDV then)    68,00,000     22,00,000 × 376 ÷ 100 = 82,72,000   7,28,000    8,50,000.00   1,45,600.00   1,45,600.00
F           8,00,000 (below price)     82,00,000      8,00,000 × 376 ÷ 100 = 30,08,000  59,92,000   10,25,000.00  11,98,400.00  10,25,000.00
G           valued 31-3-2001: price    79,30,000     as None                            49,76,800                                9,91,250.00
D, TY 2026-27                          70,00,000     20,00,000 × 384 ÷ 100 = 76,80,000  13,20,000
```

**Notices.** None entered for land held before the date: "may be taken as its cost of acquisition" (C5a). F: "raises the
tax" (C1a). G: "only one for 2001-04-01" (C4a). A plot bought 1-6-2005 with a value entered: no row reaches it, the price
stands (gain 90,00,000 − 40,00,000 − 70,000 = 49,30,000) and an unattributed notice says the value "is not taken" (C4a).

### W-226 — a land sale received by gift, will or inheritance

Cited by `tax/planning/portfolio/PreviousOwnerCapitalGainsTest.java`, `tax/engine/rules/definition/PreviousOwnerModesTest.java`
and `portfolio/trade/service/PropertyReceivedSaleServiceTest.java`.

#### Tests (figures by hand)

A land or building received under a gift or will, or by succession, inheritance or devolution, is costed at what its
previous owner paid, with the previous owner's acquisition charges and each owner's improvements (2025 s.73(1) Table Sl. 1;
1961 s.49(1)(ii), (iii)(a)). The previous owner's holding counts as the seller's (2025 s.2(101)(c)(B)(I); 1961 s.2(42A)
Explanation 1(i)(b)), so the term, the indexation's first year (D-1216 C4a) and the 1-4-2001 option run from the previous
owner's date; whether the land was acquired before 23-7-2024, for the indexed limb, is the seller's own date (C5a).

Cost Inflation Index as shipped: 2001-02 100, 2003-04 109, 2010-11 167, 2019-20 289, 2025-26 376, 2026-27 384. The father
bought on 1-7-2003 for 40,00,000 unless stated; sold 1-10 of the tax year, stamp-duty value equal to the price; no sale
charges. Tax is the lesser of 12.5 % of the gain and 20 % of the indexed gain (land acquired before 23-7-2024).

```
Case                                   Gain          Indexed cost                                      Indexed gain    12.5 %         20 %           Tax (TY 2025-26)
A  inherited 1-8-2019, 1,60,00,000     1,20,00,000   40,00,000 × 376 ÷ 109 = 1,37,98,165.14            22,01,834.86    15,00,000.00   4,40,366.97    4,40,366.97
B  inherited 10-1-2025, sold 1-12-2025 1,20,00,000   none: received after 23-7-2024 (C5a)              —               15,00,000.00   —              15,00,000.00 + notice
C  father bought 1-6-1995 for 5,00,000, valued 20,00,000 on 1-4-2001 (stamp-duty value 18,00,000), gifted 1-5-2010, 1,00,00,000
                                       82,00,000     18,00,000 × 376 ÷ 100 = 67,68,000                 32,32,000       10,25,000.00   6,46,400.00    6,46,400.00
D  A with 2,40,000 stamp duty paid     1,17,60,000   42,40,000 × 376 ÷ 109 = 1,46,26,055.05            13,73,944.95    14,70,000.00   2,74,788.99    2,74,788.99
   by the father
W  A by will, 2,00,00,000; father's    1,45,00,000   1,37,98,165.14 + 10,00,000 × 376 ÷ 167 (22,51,497.01)
   10,00,000 on 1-5-2010, seller's                   + 5,00,000 × 376 ÷ 289 (6,50,519.03) = 1,67,00,181.18  32,99,818.82  18,12,500.00   6,59,963.76    6,59,963.76
   5,00,000 on 15-1-2020
A, TY 2026-27                          1,20,00,000   40,00,000 × 384 ÷ 109 = 1,40,91,743.12            19,08,256.88
E  a purchase                          unchanged: every earlier case above stands
```

**Term.** B is long-term: held 1-7-2003 → 1-12-2025, the father's holding counted; the seller's own ten months and three
weeks would be short-term. **Notices.** B carries an ATTENTION notice on `CG-COST-PREVIOUS-OWNER`: the indexed limb
"turns on when you acquired it", 2025-01-10, not the previous owner's 2003-07-01. A previous owner entered on a row whose
mode no version lists (read back as `PURCHASE`) is not taken, with a notice saying so; the row's own nil cost then stands
(gain 1,60,00,000). The other reading of C4 (indexing from the seller's year, 2019-20) gives A 15,00,000 and C 10,25,000;
of C5 (the previous owner's date), B 4,40,366.97 (`plans/W-226.md` (tag docs-history-m6)).

### W-453a — a previous owner whose cost cannot be ascertained

Cited by `tax/planning/portfolio/UnknownCostCapitalGainsTest.java` and `portfolio/trade/service/PropertyReceivedSaleServiceTest.java`.

#### Tests (figures by hand)

Where the cost for which a standing previous owner (W-226) acquired the property cannot be ascertained, the cost of
acquisition to them is the fair market value on the date it became their property (2025 s.90(11); 1961 s.55(3)). The
entry leaves the cost out and gives that value. The value is the previous owner's whole cost of acquisition, so their
acquisition charges are not added to it (D-1218 C3a); a year with no row lets the value stand nowhere, and the previous
owner is costed at nil with an ATTENTION notice (C4a).

Cost Inflation Index as shipped: 2001-02 100, 2003-04 109, 2025-26 376, 2026-27 384. The father acquired on 1-7-2003, his
cost unknown, the plot worth 35,00,000 that day; inherited 1-8-2019; sold 1-10 of the tax year for 1,60,00,000, stamp-duty
value equal to the price. Tax is the lesser of 12.5 % of the gain and 20 % of the indexed gain.

```
Case                                   Gain          Indexed cost                                      Indexed gain    12.5 %         20 %           Tax
A  TY 2025-26                          1,25,00,000   35,00,000 × 376 ÷ 109 = 1,20,73,394.50            39,26,605.50    15,62,500.00   7,85,321.10    7,85,321.10
B  A with 2,40,000 stamp duty entered  as A: the value is the whole cost, the charge line nil (C3a)                                                  7,85,321.10
C  grandfather 1-6-1990, value 2,00,000; 20,00,000 on 1-4-2001 (stamp-duty value 18,00,000); will 1-5-2010; 1,00,00,000
                                       82,00,000     18,00,000 × 376 ÷ 100 = 67,68,000                 32,32,000       10,25,000.00   6,46,400.00    6,46,400.00
D  A, TY 2026-27                       1,25,00,000   35,00,000 × 384 ÷ 109 = 1,23,30,275.23            36,69,724.77
E  A with the value's row removed      1,60,00,000   cost nil (C4a) + notice "computed at a nil cost"
```

**Bite checks**, restored byte for byte: the charges added to the value — case B 6,19,743.12 (37,40,000 × 376 ÷ 109 =
1,29,01,284.40; 20 % of 30,98,715.60); the value taken without its row — case E 1,25,00,000; the value's row reaching an
owner who entered a cost — 7 errors in `PreviousOwnerCapitalGainsTest`; the seller's own date for the previous owner's —
4 failures.

### W-453b — a property whose value was taxed as its receiver's income

Cited by `tax/planning/portfolio/TaxedOnReceiptCapitalGainsTest.java` and `portfolio/trade/service/PropertyReceivedSaleServiceTest.java`.

#### Tests (figures by hand)

Where a property's value has been taxed as its receiver's income — a gift from someone not a relative, or a purchase below
its stamp-duty value — its cost of acquisition is the value taken into account then (2025 s.73(1) Table Sl. 17 with
s.92(2)(m); 1961 s.49(4)). The entry gives the amount taxed (`taxedOnReceiptRupees`); the cost is what was paid plus it
(D-1219 C3a), the whole cost, so the acquisition charges are not added (C4a). It governs a previous owner entered with a
gift: their cost and date are not taken, and the holding and the indexation's first year are the day received (C5a). A
year with no row computes the sale without it, with an ATTENTION notice (C6a).

Cost Inflation Index as shipped: 2003-04 109, 2018-19 280, 2019-20 289, 2025-26 376, 2026-27 384. Sold 1-10 of the tax
year, stamp-duty value equal to the price, no sale charges. Tax is the lesser of 12.5 % of the gain and 20 % of the indexed
gain.

```
Case                                        Gain          Indexed cost                                 Indexed gain     12.5 %         20 %           Tax
P  bought 1-6-2018 for 50,00,000, 20,00,000 taxed; sold for 1,00,00,000, TY 2025-26
                                            30,00,000     70,00,000 × 376 ÷ 280 = 94,00,000            6,00,000         3,75,000.00    1,20,000.00    1,20,000.00
   (nothing taxed, as before)               50,00,000     50,00,000 × 376 ÷ 280 = 67,14,285.71         32,85,714.29     6,25,000.00    6,57,142.86    6,25,000.00
Q  P with 4,90,000 stamp duty entered       as P: the value is the whole cost, the charge line nil (C4a)                                                 1,20,000.00
G  gift 1-8-2019, 40,00,000 taxed; the friend bought 1-7-2003 for 10,00,000; sold for 1,60,00,000
                                            1,20,00,000   40,00,000 × 376 ÷ 289 = 52,04,152.25         1,07,95,847.75   15,00,000.00   21,59,169.55   15,00,000.00
D  P, TY 2026-27                            30,00,000     70,00,000 × 384 ÷ 280 = 96,00,000            4,00,000
E  P with the row removed                   50,00,000     the price (C6a) + notice "is not taken"
```

**Bite checks**, restored byte for byte: the charges added beside the value — 1 failure (case Q's charge line 4,90,000);
the previous owner left standing beside Sl. 17 — 1 failure (case G's indexed gain 22,01,834.86: 40,00,000 × 376 ÷ 109 =
1,37,98,165.14, the C5b figure); the amount taxed alone as the cost — 4 failures (case P 20,00,000).

### W-453c — a property received on a partition, a liquidation or a pre-1987 dissolution

Cited by `tax/planning/portfolio/ReceivedByOtherModesCapitalGainsTest.java` and `tax/engine/rules/definition/PreviousOwnerModesTest.java`.

#### Tests (figures by hand)

An HUF partition and a company's liquidation are previous-owner modes in both years (2025 s.73(1) Table Sl. 1(c), (f)
with s.70(1)(a); 1961 s.49(1)(i), (iii)(c)); a dissolution of a firm, BOI or AOP only under the 1961 Act and only where
the seller received the asset before 1-4-1987 (s.49(1)(iii)(b)) — the row's `receivedBefore` (D-1220 C1a, C2a). Where
the seller was assessed on a liquidation's distribution, its fair market value on that date is the cost (2025 s.90(9)(c);
1961 s.55(2)(b)(iii)), entered as the valuation dated the day received (C3a, C4a), the whole cost (C6a), the company not
standing and the holding counted from the distribution (C5a).

Cost Inflation Index as shipped: 2001-02 100, 2003-04 109, 2019-20 289, 2025-26 376, 2026-27 384. Sold 1-10 of the tax
year for 1,00,00,000 at that stamp-duty value, no charges. Tax is the lesser of 12.5 % of the gain and 20 % of the indexed
gain.

```
Case                                        Gain          Indexed cost                                 Indexed gain     12.5 %         20 %           Tax
H  partition 1-8-2019; the HUF bought 1-7-2003 for 20,00,000
                                            80,00,000     20,00,000 × 376 ÷ 109 = 68,99,082.57         31,00,917.43     10,00,000.00   6,20,183.49    6,20,183.49
L  liquidation 1-8-2019, valued 60,00,000 that day; the company bought 1-7-2003 for 20,00,000
                                            40,00,000     60,00,000 × 376 ÷ 289 = 78,06,228.37         21,93,771.63     5,00,000.00    4,38,754.33    4,38,754.33
L0 L without the valuation                  as H: the company's cost                                                                                 6,20,183.49
L2 L valued 1-9-2019                        as H, with the notice "is not taken"                                                                     6,20,183.49
X  dissolution 1-3-1986; the firm bought 1-6-1980 for 1,00,000
                                            99,00,000     1,00,000 × 376 ÷ 100 = 3,76,000              96,24,000        12,37,500.00   19,24,800.00   12,37,500.00
X1 X received 1-6-1987                      1,00,00,000   nil (the firm not taken; notice)             1,00,00,000      12,50,000.00   20,00,000.00   12,50,000.00
X2 X, TY 2026-27                            1,00,00,000   nil (no 2025 dissolution mode; notice)
D  H, TY 2026-27                            80,00,000     20,00,000 × 384 ÷ 109 = 70,45,871.56         29,54,128.44
```

**Bite checks**, restored byte for byte: `receivedBefore` ignored — 1 failure (case X1 at X's 12,37,500); the company
left standing beside the value — 1 failure (case L's indexed gain 0.00, indexed from 2003-04); `DISSOLUTION` added to
TY 2026-27's row (relocked, then the row and both locks restored) — 1 failure (case X2's gain 99,00,000).

### W-137 — background jobs, auto-archive and retention purge

Moved verbatim from `plans/W-137.md` "Tests, by hand (as of a fixed `Clock`)" (W-357b10d, C1a); `TaxJobsIntegrationTest` cites it.

- **Archive:** at 2026-11-06, 18 months back is 2025-05-06.
  - A `DRAFT` last changed 2025-05-05 → archived; one changed 2025-05-07 → kept.
  - The primary, or a `READY` draft, both changed 2025-05-05 → kept.
- **Purge, archived:** at 2026-11-06, 12 months back is 2025-11-06. `archived_at` 2025-11-05 → deleted with its
  revisions and computations; 2025-11-07 → kept.
- **Purge, acted on, TY 2025-26:** the year ends 31-3-2026, and its 8 succeeding years end 31-3-2034.
  - At 2034-03-31 → kept; at 2034-04-01 → deleted.
  - The same, archived by the user 2026-05-01, at 2027-06-01 → kept (12 months passed, 8 years not).
- **No pack:** an `ACTED_ON` draft for TY 2019-20 → kept, one failure row naming 2019-20.
- **Lease:** a second runner while a lease is live → does nothing; after expiry → runs. A run on stale data
  (fencing token moved on) → stops before deleting.
- **Engine:** `longestCarryForward` for TY 2025-26 and 2026-27 → 8, read from the shipped packs; a fixture pack
  without the rows → empty.
- **Probes:** drop the `acted_on_at` check → the archived-after-acting case is deleted, so its test fails; bypass the
  lease → the second-runner test fails.

### W-235 — erasure on request

Moved verbatim from `plans/W-235.md` "Tests, by hand" (W-357b10d, C1a); `TaxErasureIntegrationTest` cites it.

- Request 2026-11-07T10:00Z, hold P1Y → `eraseOn` 2027-11-07T10:00Z. Purge at 2027-11-07T09:59Z → kept; at 10:00Z →
  every row with that `profile_id` gone, in all ten collections, and its access records; another profile on the same
  account untouched.
- After the request: `GET` profile → 400 "This account holds no such profile"; compute → the same; registering the
  same PAN on a new profile → 201 (digest freed). A second request → 400 (already held, not reset).
- Purge run twice → the second changes nothing.
- **Probes:** purge ignores the hold → the 09:59Z case fails; `pan_digest` kept → the re-register case fails (409/400).
