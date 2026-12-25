# WealthLens chit fund backend implementation brief

Start with the [monthly calculator MVP](MVP.md). Its estimate is **3–5 engineering days** for implementation, independent checks and review.

This document and the [ordered work items](WORK-ITEMS.md) record the extended backlog for the supplied 36-section specification. The [independent reference cases](REVIEW.md#independent-10-lakh-reference) and [domain and source research](../chit-fund-calculator-proposal.md) also support the MVP.

## When scheduling the extended backlog

Review and re-estimate the backlog against the shipped MVP before scheduling P0.1. Identify the owner-approved baseline and target branch. Use the repo’s item workflow, including approval before building, sizing, the five-role explain and report, and review before commit. Keep one item in flight. An approved plan does not grant commit or push authority.

## Extended backlog estimates

These are planning ranges for one implementation stream with independent review, fixes and CI verification on a suitable baseline. Scope, package sizing and elapsed review turnaround will be clearer after P0.1. Engineering days include review and fixes. Calendar estimates assume five working days per week and exclude external waiting.

| Milestone | Engineering days | Approximate elapsed effort |
| --- | ---: | --- |
| P0.1 contract and independent reference handoff | 1–2 | Part of P0 |
| P0 verified foundation and statement API | 15–25 total | 3–5 weeks from start |
| P1 optimisation, comparisons and verified rule support | 18–30 additional | 7–11 weeks cumulative |
| P2 consolidation and documented exceptional-event analytics | 8–15 additional for the deterministic subset | Re-estimate after P1 |
| P2 data-gated forecasting, automated legal workflows and foreman accounting | Estimate after data and rules are approved | Depends on source coverage and product scope |

P0 can ship as a usable standalone calculation API once the foundation, irregular payments, reconciliation, independent math and API gates pass. User-supplied limits can support conditional decision analysis while jurisdiction-specific rule packs are researched. Where legal verification is a requirement for a particular operation, report the unverified state and withhold any claim of legal permissibility.

## Repository audit at the planning baseline

| Area | Finding and implementation decision |
| --- | --- |
| Runtime and build | Java 25, Spring Boot 4.1.0, Maven wrapper/reactor, Spring Modulith and springdoc. Maven profiles separate unit and integration tiers. Local commands and CI coverage follow the current repository rules. |
| Ownership and storage | The stateless `finance` module exposes public arithmetic and depends on `shared`. No existing chit controller, DTO, dataset, entity, migration, fixture or endpoint was found in the audited backend or API collection. Keep the new engine stateless under `finance` unless a later approved requirement calls for persistence. |
| Existing API | `POST /api/v1/public/finances/calculate` and `POST /api/v1/public/finances/interest-rate` already use validated request bodies. Add chit operations under a new child path in the same API zone. Keep existing DTOs, percentage representations, routes and error semantics. |
| Loan | `FinancesService` models monthly nominal-rate EMI with floating-point arithmetic. It ceilings the reported EMI to whole rupees, calculates total repayment using unrounded EMI and echoes the given rate in `RATE_OF_INTEREST`. It has no dated ledger. Validate a cash-flow adapter independently before reusing any convention for comparisons. Track any legacy correction as a separately adjudicated behaviour change. |
| SIP and alternatives | `StepUpSIPCalculator` solves a monthly step-up SIP target using beginning-of-month contributions. Reuse a validated convention where appropriate. Comparison needs explicit forward contributions and proceeds, fees, taxes and horizon from the supplied assumptions. |
| Rates | `shared/util/calculator/XirrCalculator` accepts a portfolio cash-flow type and uses a single Newton guess and a fixed fallback bracket. Its contract cannot tell a caller whether all roots have been found. Preserve existing portfolio use and build a neutral verified dated-rate component for the new engine. |
| Money and dates | Existing loan and SIP endpoint conventions differ. Define exact rupee/paise ledger arithmetic using `BigDecimal`, rate fractions on the new API, `LocalDate`, explicit rounding, calendar conventions and actual days over 365. The tax module’s money type belongs to that module. |
| Contracts and tests | Use existing bean validation, `ProblemDetail`, public routing and springdoc conventions. Extend finance tests, the contract checks, architecture/Modulith checks and API collection conventions when the item authorises those paths. Full tiers run on CI. |

Code and workflow references are in the [root POM](../../pom.xml), [calculators](../../backend/src/main/java/com/thiru/wealthlens/portfolio/calculator/controller/FinancesController.java), [calculators guide](../modules/calculator.md), [legacy XIRR calculator](../../backend/src/main/java/com/thiru/wealthlens/shared/util/calculator/XirrCalculator.java), and [workspace rules](../../GEMINI.md).

## Common engine and contract

- Normalise agreement and ticket data first. Keep draw count, instalment count, subscriber count and full-ticket equivalents independent. Generate separate draw and payment calendars. Model scheduled obligation overrides, dated actual transactions, forecast overrides and settlement adjustments with separate types.
- Keep an obligation ledger, an external cash ledger and a non-cash or pending settlement ledger. Give sources and allocations stable references and effective dates. Preserve actual inputs when projected outcomes or rules change. Keep gross cash totals when aggregating same-day amounts for rate calculations.
- Compute draw and ticket entitlement, commission and discount distribution. Reconcile each prize against disbursements, offsets, withholdings, charges and receivables. Require documented funding for excess allocations. Payment allocation reduces the appropriate due balance once and carries unallocated cash separately.
- Derive all statements, metrics and scenarios from the same cash flows. The statement reports actual, forecast and projected lifecycle totals separately. Expose unresolved data and affected metrics. Optimisation compares complete dated alternatives with the same opening position, valuation date, benchmark and horizon.
- Keep financial mathematics behind a neutral dated cash-flow interface. Use exact money for ledgers and allocations. Determine and document internal precision, residual and rounding policy in P0.1. Rate results distinguish conventional investment return, financing cost, mixed lifecycle XIRR, ambiguity, proved absence, indeterminacy, incomplete data and numerical verification limits. A verified unique rate may have an effective monthly equivalent. A mixed rate cannot be labelled a loan APR.
- Keep controllers limited to validation and orchestration. Provisional `/api/v1/public/finances/chits` operations group schedule, statement, scenario and decision requests around shared DTOs. Use structured status, diagnostics, warnings and methodology versions. Return domain outcomes in successful responses for a well-formed request with no admissible rate or no feasible option. Return existing-style validation problems for malformed input. P0.1 records the final path and DTO decisions.
- Keep resource budgets bounded by configuration for requests, monetary digits, schedules, dates, allocations, candidates and numerical work. Record validation and numerical limits in responses where they affect coverage. Report a limited search without certifying a global optimum. Reuse the existing API zones and security conventions. Avoid financial payloads in routine logs and new persistence.

## Financial and regulatory release gates

1. All four ₹10 lakh settlement explanations have reconciled dated ledgers, nominal results, XNPV reference values and a justified XIRR root-count status. The credit and future-subscription offset affect payments once. A deferred payout remains a receivable until externally paid. An unexplained difference remains unresolved.
2. Irregular schedule overrides and actual short payments have distinct meanings. Approval of an obligation revision does not overwrite cash history. Agreement comparisons preserve actuals from the stated as-of date.
3. Payout, bid and alternatives rankings use explicit constraints and objectives. Ambiguous or economically incomparable XIRRs cannot decide a ranking. A forecast or historical range supplies assumptions about auction discounts, and winning probability stays unavailable without validated historical data.
4. For a verified rule, record jurisdiction, applicable event or agreement date, effective interval, agreement applicability, authoritative Gazette source, cited provision, verification status and date. Audit historical 30%/40% and 5%/7% text, amendments, commencement, territorial applicability and savings independently. Check duration, registration, security, withholding, obligations, discount distribution, and state rules. Apply GST and tax only with verified applicability or clearly identified user inputs. Report unverified, disputed or unsupported rules explicitly. Preserve actual historical amounts and flag conflicts. [Domain and source research](../chit-fund-calculator-proposal.md#rules-to-verify-for-each-supported-jurisdiction)
5. Publish examples and coverage, open limitations, compatibility decisions and actual test evidence. Use the [review gates](REVIEW.md#release-evidence) before calling a milestone verified.
