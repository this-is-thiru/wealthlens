# Chit fund calculator MVP

Implement one stateless Spring Boot calculation in the existing `finance` module. The first release models a single full ticket in a monthly INR chit. It answers what the subscriber expects to pay, receive and have left to pay when the payout is early, in the middle, or at the end. Estimate **3–5 engineering days** for implementation, independent checks and review. Repo approval and CI turnaround can extend elapsed time.

## Inputs

| Input | Meaning |
| --- | --- |
| Gross chit amount | The stated full-ticket prize basis, in rupees. |
| Instalment count or years plus months | Each month represents one instalment. If both forms are supplied they must agree. |
| First instalment date and default monthly amount | Generate monthly dates from the original calendar anchor. For example, 31 January produces the last valid date in February and 31 March. |
| Individual monthly amount overrides | Optional list of instalment numbers and replacement planned amounts. All other months use the default. Allow explicit zero, reject duplicates and keep the entered amounts visible. |
| Payout amount and either its month number or its date | A month number uses the scheduled date for that month. An explicit date stands as entered. The value is the expected or stated net cash receipt. |
| Explanation of the difference | Optional documented auction discount, deferred cash amount and date, or subscription offset with target month amounts. Accept an optional subscriber discount credit targeted at a month, such as a ₹2,500 credit on month 11. Leave the difference unresolved when its explanation is missing. |
| Benchmark and valuation date | Optional effective annual rate, expressed as a decimal fraction, and optional valuation date defaulting to the first instalment date. |

Use `LocalDate` and exact INR money through aggregation and credit allocation. Treat overrides as planned amounts before explicitly entered credits. If the user already entered the lower cash payment in an override, applying the same benefit as a credit would double count it. Document the input basis and show base amount, credit and resulting cash payment per row. Validate a credit against its target month and available offset and reject duplicated deduction or over-allocation. A monthly override represents a projection, and gives no evidence of an actual payment, waiver or arrear.

Reconcile gross prize basis against the primary receipt, auction discount, deferred cash and subscription offset. Show a remaining unexplained amount when entered components explain only part of the gap. A subscriber discount credit is a separate benefit against subscriptions. It never enters prize reconciliation or inflows. Validate inconsistent durations, amounts outside the supported currency scale, invalid dates and payouts or components exceeding the prize basis.

## Outputs

- A dated projection with the instalment number, planned subscription, credit or offset, cash outflow, and dated payout entries. Preserve gross paid and received separately, including when a payout and instalment occur on the same day.
- Total cash paid, total cash received, nominal net gain or cost, and projected cash still payable after the primary payout date. The remaining total includes scheduled payments strictly after that date. Show any same-date instalment in the schedule.
- The prize gap and documented explanation. An auction discount reduces prize entitlement. A deferred amount creates an additional cash receipt on its supplied date. A subscription offset reduces external cash payments for its allocated months. An unknown difference leaves a warning and the projection is labelled conditional on the entered cash flows.
- XNPV if a benchmark is supplied. For each signed external flow, divide its amount by `(1 + rate)^(days from valuation date / 365)`, then sum. A zero benchmark gives the nominal net cash result. Reject a benchmark at or below −100%.
- Effective annual XIRR only when the complete model has a verified unique rate. For the MVP, net same-day flows and use a bounded, residual-checked solve for a cash-flow sequence with one chronological sign change. Return a structured unavailable status and reason for a mixed sequence, limited numerical verification, incomplete data or an indeterminate sequence. If every nonzero net cash flow has the same sign, report no finite rate. XIRR unavailable is a valid result. Never label an auction discount or a mixed rate as loan APR.

Use one additive endpoint in the existing public finance API and reuse the established validation and error conventions. The calculation is in-memory and uses supplied agreement assumptions. The extended backlog owns transaction imports, full arrears accounting, arbitrary calendars, optimisation, product comparisons and jurisdiction-specific compliance.

## Acceptance

1. Generate twenty ₹50,000 rows for a ₹10 lakh example. Pay out ₹9 lakh in month 10. With a confirmed ₹1 lakh auction discount, remaining cash after month 10 is ₹5 lakh and nominal cost is ₹1 lakh. With the gap unexplained, the same entered cash flows have the same totals and an unresolved status.
2. Run all four [independent reference cases](REVIEW.md#independent-10-lakh-reference) with the stated dates and benchmark. Verify totals and XNPV against the reference. In the commission example use the supplied ₹2,500 subscriber credit. In the deferred case include ₹1 lakh at maturity, and in the offset case reduce cash for instalments 11 and 12 to zero. The MVP may return a mixed-flow rate status without enumerating roots. The reference results are a guard against a solver selecting an unverified rate.
3. Check one and several irregular payment amounts, the original month-end anchor across February, explicit payout dates and payout months at the beginning and end. Verify duplicate or out-of-range overrides, credit exceeding the target and simultaneous cash movements. Verify 10% XIRR for ₹1 lakh paid and ₹1.10 lakh received exactly 365 days later, as well as the reversed-sign financing case and a zero-rate case.
4. Return the diff, route and request/response example, chosen numerical tolerance, and actual results from the relevant named tests. Follow the repository's approval, review and CI rules.

## Launch prompt

> Read AGENTS.md, its required sources, and docs/chit-fund-build/MVP.md. Prepare only the monthly chit calculator described in MVP.md. Check the existing finance endpoints, applicable money types and baseline changes before planning. Use the independent reference cases for acceptance and follow the repository's plan approval and review gates. Return the diff and actual verification evidence for independent review.
