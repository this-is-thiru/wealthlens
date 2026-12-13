# Independent review and release evidence

For the first release, apply the [MVP acceptance criteria](MVP.md#acceptance). The four reference cases below provide the financial checks. Rate-root enumeration, legal validation and optimisation review apply to their respective extended backlog packages.

## What to return after each approved package

Provide the package ID, approved plan and acceptance criteria, baseline and branch, changed paths and reviewable diff or commit, ownership decisions and scope changes. Include commands that actually ran, exit status, test counts or report paths, reference results where applicable and any verification still pending. Keep commit and push instructions separate. Consult the [workspace rules](../../GEMINI.md) for allowed local commands and release workflow.

## Review protocol

1. Check that the normal API entry points use the shared engine and that existing callers keep their established contracts. Inspect DTO units, request limits, validation outcomes, path ownership and diagnostics. Check that the diff contains only the approved backend/doc scope.
2. Trace each material total to dated source rows and original IDs. Compare assessed obligations, cash movements and settlements independently. Challenge duplicate transaction IDs, repeated offsets, inverted directions, unreconciled gaps, reversals, missing amounts, explicit zeros, paise rounding, as-of cutoffs and events after maturity.
3. Rebuild statements for the four golden cases. Independently verify numeric values and rate count, residual and interpretation. Stress month-end and leap-day schedules, irregular amounts, transaction splitting, dates before valuation and close or extreme roots.
4. For strategy packages, recalculate candidates from the same opening position and verify winning candidates and ties against every reported constraint. Challenge missing history, payout delay, peak within-month liquidity, no-feasible outcomes, resource-limit outcomes and objectives based on unusable rates.
5. For rule packages, match every rule to the actual source and operative text and check effective date, jurisdiction and agreement scope. Keep law, contract, actual event and forecast assumption distinguishable in code and results. Legal verification requires its own evidence.
6. Run only the repository-permitted named local tests and validation. Verify full unit, integration and relevant contract tiers in CI at the reviewed head. Inspect report contents and actual outputs. A pending tier stays pending in the review.

## Independent ₹10 lakh reference

One full ticket in an equal-ticket group has a ₹10,00,000 gross prize basis. Scheduled subscriptions are ₹50,000 on each first of the month from 1 January 2026 through 1 August 2027. In every version the initial ₹9,00,000 prize receipt and instalment 10 occur on 1 October 2026. XNPV uses a valuation date of 1 January 2026 and an 8% effective annual benchmark, at Actual/365. Amounts below are INR. Remaining external payments are measured after the month-10 payment and prize receipt.

| Case | Settlement explanation | Total cash paid | Total cash received | Remaining cash payments | Nominal net | XNPV at 8% | Admissible effective annual XIRRs |
| --- | --- | ---: | ---: | ---: | ---: | ---: | --- |
| A | ₹1,00,000 entirely forgone as auction discount | 10,00,000 | 9,00,000 | 5,00,000 | −1,00,000 | −92,047.99 | None |
| B | ₹50,000 commission included in discount. The other ₹50,000 is distributable over 20 eligible ticket-equivalent weights. The subscriber's ₹2,500 credit makes instalment 11 cash ₹47,500. | 9,97,500 | 9,00,000 | 4,97,500 | −97,500 | −89,703.21 | None |
| C | Documented ₹10,00,000 entitlement. The outstanding ₹1,00,000 is paid on 1 August 2027 in a second tranche. | 10,00,000 | 10,00,000 | 5,00,000 | 0 | −3,503.20 | −99.9708032962%, −41.0037260941%, 0% |
| D | Documented ₹10,00,000 entitlement. A ₹1,00,000 non-cash offset satisfies instalments 11 and 12, which have zero external payment. This is a hypothetical agreement scenario. | 9,00,000 | 9,00,000 | 4,00,000 | 0 | +1,447.51 | 0%, +28.6114858334% |

The golden schedule distinguishes a subscriber credit, a receivable and a subscription settlement. For A, explicitly specify no rebate or secondary receipt. For B, link the credit to the underlying discount distribution and the month-11 obligation. For C, verify the receivable before, and closure after, the second tranche. For D, verify the withholding account before and after each of the two allocations. Check outstanding, future and unresolved balances both after month 10 and at the final as-of date. Same-day netting produces ₹8,50,000 on 1 October in every case and +₹50,000 on 1 August in C, while gross cash-payment and receipt totals remain separately visible.

### Reference method and tolerated error

Run `python3 docs/chit-fund-build/verify_reference.py` from the repository root. The reference uses Python's standard library, an independent calendar, 60-digit Decimal XNPV and exact integer polynomial coefficients for daily cash flows. Under `x = (1+r)^(-1/365)`, the full rate domain `r > -1` maps to `0 < x < infinity`. For each case, divide out exact `x−1` factors. Apply Descartes' rule to the translated polynomial to bound roots in `x > 1`, and to the translated reciprocal polynomial to bound roots in `0 < x < 1`. A and B have zero variations in both intervals. C has two variations above 1 and D one below 1. Exact rational sign brackets in disjoint intervals account for the full bounds, certifying the count. Decimal bisection supplies the displayed rate values. A single spreadsheet XIRR output is insufficient to establish the count.

Compare nominal amounts and ledger balances exactly at currency precision. For the four P0 dated fixtures, target XNPV absolute error ≤ ₹0.005 before presentation rounding and require the displayed values above. Target absolute annual-rate fraction error ≤ 1e-10 and normalised residual ≤ 1e-10 for each numerically located reference root. Normalise by the sum of absolute discounted flows. Check exact zero roots directly. Record expected and observed values, absolute or relative difference as meaningful, tolerance and verification status. Any tolerances outside the reference set need a documented rationale and corresponding boundary tests. [Reference script](verify_reference.py)

### Additional rate acceptance cases

Use exactly 365 days between dates for analytical annual-rate fixtures. Sign the flows from the subscriber's perspective.

| Annual cash flows in units of ₹1 lakh | Expected |
| --- | --- |
| `−1, +1.10` | Unique 10% investment return |
| `+1, −1.10` | Unique 10% financing cost |
| `−1, +1` | Unique 0% |
| `−1, +2.30, −1.32` | 10% and 20%, ambiguous |
| `−1, +2.20, −1.21` | 10% repeated root, mixed interpretation |
| `−1, +1, −1` | No admissible real root |

Also review all-positive, all-negative, all-zero, single-day both net zero and non-zero, missing dates/amounts, unsorted duplicate dates, very short intervals, large positive rates, near-−100% rates and a deliberately exhausted numerical budget. Verify scaling invariance, same-day splitting/reordering and preservation of gross receipts and payments. Compare XNPV to net cash at zero benchmark.

## Release evidence

For each milestone's final report, give the audit findings, architecture and reused logic, changed files, verified defects and any behavioural change, API endpoints and compatibility, formulas and precision, reference results, capability and test coverage, actual executed tests, sourced rules and unresolved interpretations, limits, risks and the next eligible package. Use this coverage status consistently.

| Status | Evidence required |
| --- | --- |
| Implemented and verified | Acceptance checks and applicable independent and CI results are available at the reviewed head. |
| Implemented but verification incomplete | Code exists and the absent evidence is identified. |
| Partially implemented | State the usable subset and the remaining behaviour. |
| Not implemented | No feature contract claims support. |
| Blocked by missing information | Identify the exact missing agreement, source, dataset or product decision. |

## Monthly MVP verification

The implemented MVP returns dated prize receipts for both regular and off-cycle dates. It withholds XIRR while the prize gap is unexplained, validates the timing and amounts of documented settlements, and defaults the XNPV valuation to the first instalment date even when that instalment costs zero. XNPV outside the numerical range has an explicit status and leaves the nominal cash totals available.

The final local verification passed 42 targeted calculator, money, request validation, response contract and Modulith tests. Six standalone MVC checks exercised the response and input validation. All four dated reference cases reproduced the expected results. Full CI tiers remain pending.
