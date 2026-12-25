# Plan for W-563 — Compare chit payout months at a common benchmark

**Approval.** “W-563 approved”.

**Purpose.** Let a subscriber compare payouts in rupees at a common benchmark and see a scenario annualized percentage when they supply funding and reinvestment rates.

**Files to create**

- `backend/src/main/java/com/thiru/wealthlens/finance/chit/ChitMirr.java` for the dated MIRR formula and its result.
- `backend/src/test/java/com/thiru/wealthlens/finance/chit/ChitMirrTest.java` for independently derived formula and outcome tests.

**Files to modify**

- `backend/src/main/java/com/thiru/wealthlens/finance/chit/ChitMonthlyRequest.java` to add optional `mirrAssumptions` with required `fundingRate` and `reinvestmentRate` when provided.
- `backend/src/main/java/com/thiru/wealthlens/finance/chit/ChitMonthlyResponse.java` to add the optional `mirr` result with its status, annual rate when available, and the supplied rates. Include the first and last non-zero cash-flow dates when a rate is available.
- `backend/src/main/java/com/thiru/wealthlens/finance/chit/ChitMonthlyCalculator.java` to apply MIRR to the reconciled cash flows and report incomplete settlement when assumptions are supplied but the prize gap is unexplained.
- `backend/src/main/java/com/thiru/wealthlens/finance/chit/ChitXirr.java` to let both rate calculations reuse the aggregation of exact cash flows by date.
- `backend/src/test/java/com/thiru/wealthlens/finance/chit/ChitMonthlyCalculatorTest.java` for request construction and tests of the new calculation through the calculator.
- `backend/src/test/java/com/thiru/wealthlens/integration/ChitMonthlyIntegrationTest.java` for the optional request and response, validation, and the existing response shape when assumptions are omitted.
- `docs/modules/calculator.md` for the API fields and a copy-paste curl comparison that ranks the poster's offered payout months by XNPV.

**Inputs and reference values**

| Value | Source or derivation |
|---|---|
| Actual days divided by 365 | Existing convention in [finance module documentation](../../modules/calculator.md) and [the calculator proposal](../../chit-fund-calculator-proposal.md#returns-financing-cost-and-comparison). |
| Funding and reinvestment rates strictly above −100%, expressed as annual fractions | The domain of the annual compound factor for dated powers. The existing benchmark has the same lower bound. Both MIRR rates come from the request. |
| ₹5,00,000 over 20 instalments and ₹4,25,000 total paid | User-supplied Velaayudhan poster. The ₹18,750 payment in company chit month remains in the schedule, and the company row supplies no subscriber payout scenario. |
| 1 Jan 2027 and 8% for each rate | Example assumptions used in the conversation. At month 10, payment present value is ₹3,80,928.63 and receipt terminal value is ₹3,78,846.72, giving XNPV −₹45,550.33 and dated MIRR about −0.345479%. At month 15 the corresponding values are ₹3,79,459.58 and ₹4,16,212.91, giving XNPV −₹11,002.44 and dated MIRR about 6.011812%. Values were calculated independently with the formula below before rounding. |
| ₹100 out and ₹110 in, 365 days apart | The two flows are already on the valuation and terminal dates respectively. The annual rate is ₹110 / ₹100 − 1 = 10%. |

**Design sections read.** [Chit calculator proposal, returns and financing cost](../../chit-fund-calculator-proposal.md#returns-financing-cost-and-comparison), [numerical requirements](../../chit-fund-calculator-proposal.md#4-numerical-requirements-for-production), [current Finance behavior](../../modules/calculator.md), and [Microsoft's periodic MIRR definition](https://support.microsoft.com/en-us/excel/functions/mirr-function). The dated version uses the same funding and reinvestment principle with actual day intervals.

**Scope.** One projection per request on the existing public endpoint. The curl comparison calls it independently for each subscriber payout and uses the same XNPV valuation date and benchmark. It shows payout timing and net cash alongside XNPV and MIRR. Product choices about new routes, a graphical interface, or automated agreement interpretation are separate items.

**Verification**

```sh
./mvnw validate
nice -n 19 ./mvnw test -pl backend -Punit -Dtest=ChitMirrTest,ChitMonthlyCalculatorTest,ChitXirrTest,RequestContractTest,ResponseContractTest,FinishedPlanTest
```

The CI integration tier runs `ChitMonthlyIntegrationTest`. During verification, temporarily bypass the same-day aggregation or the incomplete-settlement status and confirm the matching regression test fails, then restore the implementation and rerun. The baseline run on `master` passed 33 existing tests in `ChitMonthlyCalculatorTest`, `ChitXirrTest`, `RequestContractTest`, and `ResponseContractTest`. The independent numerical probe reproduced both poster examples and the 365-day reference without modifying source.

**Post-deployment actions.** None. This calculation uses the request and produces a response without storing it.

**Risks and sizing.** One small Finance item, estimated at 200–280 lines of production and test code plus documentation. A selectable comparison horizon or a batch endpoint would warrant separate sizing. Labels should distinguish XNPV in rupees, XIRR where verified, and MIRR at the supplied assumptions. MIRR requires both a positive and a negative net cash-flow day. Same-day cancellation, incomplete settlement, and values outside numerical range each need an explicit outcome. Existing tests retain their expected numeric and status values. The current `api-collection` gitlink differs from `master`; the curl examples belong in the Finance documentation.

## Five-role review

**Architect.** Keep stateless calculation and API types inside the Finance module. Use the existing projection's settled cash flows and share the same-day netting with XIRR. The common benchmark and valuation date drive ranking by XNPV. MIRR appears alongside that ranking.

**Product manager.** The existing JSON contract continues to accept requests with only `benchmark` or neither option. When both MIRR rates are supplied, the result echoes them. The example uses the same dates for every payout month, including the instalment paid during the company chit. Access to cash by a required date remains visible through the payout date.

**Senior engineer.** Net by actual date, drop zero net days, and let the first and last remaining dates define the annualization span. Discount net payments to the first date at the funding rate and grow net receipts to the last date at the reinvestment rate. The annual rate is `expm1((ln(FV receipts) − ln(PV payments)) / years)`. Use a scaled sum in log space where needed and follow the calculator's explicit numerical-range outcome if a rate cannot be represented. Preserve the current XIRR outcomes after moving its netting to the shared path.

**Automation tester.** The existing calculation and XIRR test classes exercise the changed paths, the contract classes check that the API types remain separate from persistence, and the route integration class covers JSON binding. Expected existing values stay identical. Add a mixed-flow case with independently checked discounting, different funding and reinvestment rates, and flows netted on the payout date. Cover omitted or partial assumptions, the exclusive −100% bound, same-day cancellation, one-sign flows, outside-range results and an unexplained prize gap.

**Manual tester.** Send the following small mixed-flow request after implementation. Expect `xnpv` of −49.74, `xirr.status` of `MIXED_SIGN_CHANGES`, and `mirr.annualRate` close to −0.815034. The three net flows are −100, +150 and −100. The example dates put the first and last flows 59 days apart. The receipts grow at 12% and payments are discounted at 8%.

```sh
curl --fail-with-body -sS http://127.0.0.1:8080/api/v1/public/finances/chits/monthly \
  -H 'Content-Type: application/json' \
  --data-binary '{
    "grossAmount": 300,
    "instalmentCount": 3,
    "firstInstalmentDate": "2027-01-01",
    "defaultMonthlyAmount": 100,
    "payout": {"monthNumber": 2, "amount": 250},
    "difference": {"auctionDiscount": 50},
    "benchmark": 0.08,
    "valuationDate": "2027-01-01",
    "mirrAssumptions": {"fundingRate": 0.08, "reinvestmentRate": 0.12}
  }' | jq '{xnpv, xirr, mirr}'
```

## Steps

- [x] Record explicit approval for W-563.
- [x] Apply and verify dated MIRR and the optional endpoint fields in the targeted tests.
- [x] Verify the curl comparison and document the result.
- [x] Record verification and request review.

## Initial W-563 verification

**Architect.** The Finance projection still owns the calculation. XIRR and MIRR share the same date aggregation, with signed money kept at paise precision until the rate calculation.

**Product manager.** The example ranks by XNPV at a common benchmark and displays dated MIRR alongside payout and net cash. The HTTP check confirmed the previous response shape when assumptions are omitted and that invalid assumptions return 400.

**Senior engineer.** The new calculation uses the actual first and last non-zero net cash-flow dates. It uses log-space accumulation and emits a distinct status when annualization is outside the representable range.

**Automation tester.** The planned unit and API contract command and reactor validation passed. An isolated build with the incomplete-settlement check bypassed failed the regression test, and the same test passed with production classes. The full application integration tier is pending CI.

```text
Tests run: 45, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

```text
expected: INCOMPLETE_SETTLEMENT
 but was: AVAILABLE
```

```text
You have 0 Checkstyle violations.
BUILD SUCCESS
```

**Manual tester.** The real Finance controller, MVC validation and JSON output ran on an isolated loopback server. The mixed-flow request and the complete curl example produced the following results at the documented dates and assumptions.

```text
Mixed-flow request: XNPV -49.74, XIRR MIXED_SIGN_CHANGES, MIRR -0.815034161220066
Legacy response omits mirr
Invalid assumptions: HTTP 400
Invalid assumptions: HTTP 400
Unexplained prize gap withholds MIRR
Ranked 19 subscriber scenarios
2028-08-01: XNPV 20925.20, net 50000.00, MIRR 0.11738990331864103
2028-03-01: XNPV -11002.44, net 0.00, MIRR 0.06011812162040071
```

## Review changes

The owner requested the agreed handling with “sure all and make best tool man”.

- [x] Add `xirr.interpretation` for verified unique results in `ChitXirr.java`, based on the sign of the first non-zero net cash-flow day. Cover the two 10% examples, zero and negative rates, a cancelled first day, and JSON omission for an unavailable rate in `ChitXirrTest.java` and `ChitMonthlyIntegrationTest.java`.
- [x] In `docs/modules/calculator.md`, show the two XIRR labels, identify MIRR as an annualized scenario rate with its assumptions, and use the existing `conditional` flag to keep provisional XNPV values out of the ranking.
- [x] Rerun the named tests, validate, and verify the curl comparison with all settlements complete and with the highest-XNPV scenario deliberately left provisional.

### Review changes verified

- **Architect.** The additive XIRR interpretation belongs to a verified result. The existing projection and conditional flag supply the comparison without a new endpoint.
- **Product manager.** The curl output puts reconciled scenarios in XNPV order and shows provisional values with their warnings. Each annualized scenario return includes its funding and reinvestment rates.
- **Senior engineer.** The interpretation comes from the first date with a non-zero net cash flow, after the residual check. The solver and the signed rate stay the same.
- **Automation tester.** The named command in Verification passed 46 tests. A test against an isolated solver with a fixed investment label failed on the cancelled-first-day financing case and passed with the production classes. Reactor validation passed. The full integration tier remains for CI.
- **Manual tester.** Loopback HTTP verified both labels and omission for a mixed result. All 19 reconciled payouts ranked. Removing the month 20 discount from the input preserved the provisional XNPV of ₹20,925.20 and put month 19 first among the 18 reconciled payouts.

```text
Tests run: 46, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
You have 0 Checkstyle violations.
BUILD SUCCESS
```

Loopback HTTP results for the two unique XIRRs and the provisional case:

```text
2027-01-01: 0.2824257257963032 FINANCING_COST
2028-08-01: 0.15122386130824766 INVESTMENT_RETURN
ranked: 18
firstEligible: 2028-07-01
provisional: 2028-08-01, XNPV 20925.20
```
