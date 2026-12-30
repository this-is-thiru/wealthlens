# `portfolio.calculator` — loan, SIP and chit calculators

> W-357b1 (D-901), written from the code at `review/taxplanning` on 2026-11-22. Every claim cites the line it was read from; a claim this
> doc cannot cite is not made. Template: `docs/taxplanning-build/plans/W-357b.md` (tag `docs-history-m3`) C2a.

## 1. Purpose

Three stateless calculators for a person planning a loan, a SIP or a monthly chit. The first works out a loan's payments, rate, principal,
term and savings. The second projects a SIP or finds the initial contribution or return needed for a goal. The third projects a single full-ticket monthly
INR chit with a dated schedule, cash totals, prize reconciliation, XIRR, optional dated MIRR and present value at an optional benchmark. Nothing is
stored and nobody need sign in: they are public arithmetic, kept in a package of their own because they read none of a user's data.

## 2. Boundaries

- A package of the `portfolio` module; it was the module `finance` until W-675 (D-1650).
- It uses only `shared/web/PublicApi` (`FinancesController.java:18`, `:25`) and `shared/util/money/RupeeAmount`. Nothing else imports from it.
- URL segment `finances` (`shared/web/ApiZones.java`, the `MODULE_PATHS` map).

## 3. Routes

All are in the **public** zone (`@PublicApi`, `FinancesController.java:25`): no token, and any `Authorization` header is ignored. Each
body is `@Valid` (`FinancesController.java:37–60`). Errors are `ProblemDetail`; a refusal is logged at WARN (W-370).

| Method and path | Request → answer | Where |
|---|---|---|
| `POST /api/v1/public/finances/loans` | `LoanRequest` → `LoanResponse`; a loan that cannot be worked out is a 400 with `refusal` (`LoanRefusal`: the reason, the missing field, the amount to exceed; W-850) | `FinancesController.java:37–40` |
| `POST /api/v1/public/finances/sips` | `SIPRequest` → `SIPResponse`; one that cannot be worked out is a 400 with `refusal` (`SIPRefusal`: the reason and the field; W-878) | `FinancesController.java:42–45` |
| `POST /api/v1/public/finances/calculate` | `FinanceRequest` → `FinanceResponse` | `FinancesController.java:47–50` |
| `POST /api/v1/public/finances/interest-rate` | `StepUpSIPRequest` → `InterestRateResponse` | `FinancesController.java:52–55` |
| `POST /api/v1/public/finances/chits/monthly` | `ChitMonthlyRequest` → `ChitMonthlyResponse`; one that cannot be worked out is a 400 with `refusal` (`ChitRefusal`: the reason, the field, the instalment, the most an amount may be; W-878). An amount finer than a paisa is still a sentence alone | `FinancesController.java:58–61` |

### Loan payments and comparisons

Send `calculationType` and the facts in the matching row (`dto/LoanRequest.java`, `service/LoanTerms.java`).

| Question | Required facts |
|---|---|
| `EMI` | `principalAmount`, `rateOfInterest`, `months` |
| `PRINCIPAL_AMOUNT` | `rateOfInterest`, `months`, either `monthlyPayment` or `totalRepaid` |
| `RATE_OF_INTEREST` | `principalAmount`, `months`, either `monthlyPayment` or `totalRepaid` |
| `TIME_PERIOD` | `principalAmount`, `rateOfInterest`, either `monthlyPayment` or `totalRepaid` |

Both new routes accept amounts up to ₹99,99,99,99,999.99 with two decimal places, and percentages with up to
six integer digits and twelve decimal places (`LoanRequest.java`, `SIPRequest.java`). A computed amount above that limit is refused as a 400 (`RupeeAmount`). Enter positive rupees and 1–600 months. The non-negative annual percent divided by 1,200 gives the monthly fraction.
When months are known, the solver uses the exact average payment from a supplied total. For an unknown term it finds the first
whole month count whose unrounded payment times that count reaches the total. At zero interest the total must equal the loan,
so the shortest term for that total is one month. A derived term may run to 1,200 months (`LoanTerms.java`).
A missing fact, insufficient payments, a payment that cannot cover more than interest, an impossible total or an unsettled rate
returns a 400 ProblemDetail.

The answer contains `loan` with `principalAmount`, annual `rateOfInterest` to four decimals, actual `months`, `monthlyPayment`,
`totalRepaid`, `totalInterest` and `lastPayment`. Payments round up to whole rupees until the final amount due. The total sums
actual payments. Each `schedule` row contains `month` (from 1), `amountPaid`, `interest`, `principalRepaid` and remaining `balance`.
Balances carry full precision between months. Changes in the displayed balances allocate principal to paise (`LoanCalculator.java`).

Optional `changes` accepts any combination of the following (`LoanCalculator.java`).

- `extra` with `amount` and `frequency` of `MONTHLY`, `YEARLY` (every twelfth month) or `ONCE` (also supply `month`).
  The regular payment stays the same.
- `otherMonths`, up to ten terms of 1–600 months at the original rate.
- `otherRates`, up to ten annual percentages over the original repayment period.

The response's optional `extra` and each entry in `otherMonths` and `otherRates` contain their own `loan` summary,
`interestSaved` and `monthsSaved`. Each compares independently to the base loan in input order. Savings subtract the
displayed totals and can be negative. Omitted lists return empty.

### SIP projection and goal

Send `calculationType` of `FUTURE_VALUE` with positive `initialAmount`, or `MONTHLY_AMOUNT` with positive `targetAmount`;
both also require the effective `annualReturnPercent`, above −100. `ANNUAL_RETURN` takes `initialAmount` and `targetAmount`
and answers the return that reaches the goal (W-801). Every question requires `months` (1–600). The optional `stepUpPercent` defaults to zero.
For a positive raise give `stepUpFrequency` of `MONTHLY`, `QUARTERLY`, `HALF_YEARLY` or `YEARLY`. Use 10 for a 10% raise
on this route (`dto/SIPRequest.java`, `service/SIPCalculator.java`).

Each deposit earns its first month's return immediately. Twelve monthly factors compound to the annual factor.
Raises begin in the second period. A goal uses the value of a ₹1 starting contribution to size the first deposit,
rounds it up to whole rupees and projects again. A return is found by halving a monthly factor between 0 and 2, so a goal
that needs more than 100% a month is refused. The answer gives `initialAmount`, `annualReturnPercent` (to four decimals), cumulative `invested`, `growth`
and `futureValue`. Each entry in `years` gives the ending `month` and the same three cumulative figures, including a
partial final year (`dto/SIPResponse.java`, `SIPCalculator.java`).

### Existing requests

**`FinanceRequest`** (`portfolio/calculator/dto/FinanceRequest.java:12` – `:19`):
- `calculationType` is required (`@NotNull`, `:13` – `:14`): one of `EMI`, `TOTAL_AMOUNT`, `PRINCIPAL_AMOUNT`, `RATE_OF_INTEREST`,
  `TIME_PERIOD`, `NONE` (`dto/enums/CalculationType.java:3` – `:10`).
- `principalAmount`, `rateOfInterest` (a **percent a year**: 12 means 12%), `timePeriod` (months), `finalAmount` and `emiAmount`
  (`:15` – `:19`). They are primitives, bound through the all-args constructor, so a missing one is refused: "Field 'x' must be a number"
  (W-365's build, D-889).

**`FinanceResponse`** (`dto/FinanceResponse.java:12` – `:17`): `principalAmount`, `rateOfInterest`, `timePeriod`, `finalAmount` and
`emiAmount` (a whole number). Only the figure asked for is filled; the rest are 0.

**`StepUpSIPRequest`** (`dto/StepUpSIPRequest.java:14` – `:26`):
- `initialAmount`, the first month's SIP, above 0 (`@Positive`).
- `stepUpRate`, a **fraction per step**: 0.10 means 10%, 0 or more (`@PositiveOrZero`). This is a different scale from `rateOfInterest` above
  (`StepUpSIPCalculator.java:85` multiplies by `1 + stepUpRate`).
- `stepUpFrequency`, required (`@NotNull`, `:20` – `:21`): `MONTHLY` (1), `QUARTERLY` (3), `HALF_YEARLY` (6) or `YEARLY` (12) months
  (`dto/enums/StepUpFrequency.java:7` – `:10`).
- `months` and `targetAmount`, each above 0 (`@Positive`). A field left out binds 0, so it is refused by name too (W-371a).

**`InterestRateResponse`** (`dto/InterestRateResponse.java:10` – `:12`): `monthlyRate` and `annualRate`, both percents with two
decimals.

**`ChitMonthlyRequest`** (`portfolio/calculator/chit/ChitMonthlyRequest.java`) — a single full-ticket monthly INR chit:
- `grossAmount` (the full-ticket prize basis) and `defaultMonthlyAmount`, each above 0 (`@DecimalMin("0.01")`), in rupees exact to paise.
  Every amount has at most 11 digits before the point and 2 after it, and every day is 1900-01-01 or later, refused naming the field (W-955).
- The length is `instalmentCount`, or `durationYears` plus `durationMonths`; both, if given, must agree (`ChitMonthlyCalculator.java`).
- `firstInstalmentDate` anchors the monthly dates; a day the month lacks is that month's last day and the anchor day returns after
  (`ChitMonthlyCalculator.monthlyDates`).
- `overrides`, one `{instalmentNumber, amount}` per instalment, replaces that instalment's planned amount; zero is a real entry, and a
  duplicate or out-of-range number is refused.
- `payout` is `amount` with exactly one of `monthNumber` (the scheduled date) or `date` (as entered).
- `difference` documents the gap. `auctionDiscount` is non-negative, `deferred {amount, date}` is dated after the primary payout, and
  `offsets [{month, amount}]` target instalments due on or after that payout. A `subscriberCredit {month, amount}` reduces the planned
  subscription separately.
- `benchmark` is a decimal fraction above −100% (a **fraction**, unlike the loan route's percent `rateOfInterest`); `valuationDate`
  defaults to the first instalment date.
- Optional `mirrAssumptions` contains both `fundingRate` and `reinvestmentRate`. Enter annual decimal fractions above −100%. For
  example, `0.08` means 8% (`ChitMonthlyRequest.MirrAssumptions`).

**`ChitMonthlyResponse`** (`portfolio/calculator/chit/ChitMonthlyResponse.java`): `payoutDate`; `schedule` (one row per instalment —
`instalmentNumber`, `dueDate`, `plannedAmount`, `credit`, `offset`, `cashOutflow`, and any same-date `payout`); `receipts` (all prize
cash receipts as `{date, amount}`, including off-cycle and deferred receipts); `totals` (`totalCashPaid`,
`totalCashReceived`, `nominalNet`, `remainingAfterPayout`, the scheduled cash strictly after the payout date); `prizeGap` (`grossBasis`,
`primaryReceipt`, `auctionDiscount`, `deferred`, `offset`, `unexplained`); `valuationDate`, `xnpv`, `xnpvStatus`, `xirr`, `warnings`
and `conditional`. Sum `receipts` to reconstruct cash received. A same-date `schedule.payout` reflects an entry in that list. Amounts
are rupees at paise scale.

**XNPV** uses the stated valuation date and Actual/365. `xnpvStatus` is `AVAILABLE`, `NOT_REQUESTED` or `OUTSIDE_NUMERICAL_RANGE`.
The last state leaves the present value empty when the benchmark, discount factors or result cannot be represented within the calculator's
numerical or monetary range. The entered cash totals remain available. When `conditional` is true, any XNPV is provisional because
part of the prize settlement is unexplained.

**XIRR** (`ChitXirr`) is withheld as `INCOMPLETE_SETTLEMENT` when the prize gap is unexplained. For a reconciled projection,
a sequence whose same-day-netted flows change sign once is solved in `r > −1` by bounded bisection with a normalised residual ≤ 1e-10.
A `UNIQUE_RATE` includes the signed `annualRate` and an `interpretation` based on the first non-zero net cash-flow day.
`INVESTMENT_RETURN` means the subscriber paid first. `FINANCING_COST` means the subscriber received cash first.
Other outcomes use `MIXED_SIGN_CHANGES`, `NO_FINITE_RATE`, `INSUFFICIENT_DATA` or `RATE_NOT_VERIFIED` and omit the interpretation.

**Dated MIRR** (`ChitMirr`) discounts net payments to the first non-zero cash-flow date at the funding rate and grows net receipts to
the last non-zero date at the reinvestment rate. It annualizes the ratio using actual days divided by 365. When `mirrAssumptions`
is supplied, `mirr` echoes both rates and reports its status. Display this as **Annualized scenario return** with both assumptions.
`AVAILABLE` includes `annualRate` as a decimal fraction and the
`startDate` and `endDate`. `INCOMPLETE_SETTLEMENT` indicates an unexplained prize gap, `INSUFFICIENT_DATA` indicates missing
positive or negative net cash-flow days, and `OUTSIDE_NUMERICAL_RANGE` indicates a rate the calculation cannot represent.

### Compare payout months by XNPV

This example uses the Velaayudhan ₹5 lakh poster. It keeps the month 2 instalment in the schedule and compares the 19 subscriber payout
months at the same benchmark and valuation date. Only reconciled scenarios with an available XNPV receive a rank. The output also
shows any provisional scenarios and any reconciled scenarios whose XNPV is unavailable. Adjust the start date and annual rates with
the environment variables in the example. The defaults are illustrative.

```bash
(
  set -o pipefail
  benchmark=${CHIT_BENCHMARK:-0.08}
  jq -cn \
    --arg firstDate "${CHIT_FIRST_DATE:-2027-01-01}" \
    --argjson benchmark "$benchmark" \
    --argjson funding "${CHIT_FUNDING_RATE:-0.08}" \
    --argjson reinvestment "${CHIT_REINVESTMENT_RATE:-0.08}" '
    [350000,null,350000,350000,350000,355000,360000,365000,370000,375000,
     385000,395000,405000,415000,425000,435000,445000,455000,465000,475000]
    | to_entries[]
    | select(.value != null)
    | {
        grossAmount: 500000,
        instalmentCount: 20,
        firstInstalmentDate: $firstDate,
        defaultMonthlyAmount: 25000,
        overrides: (
          [25000,18750,25000,18750,18750,18750,19000,19250,19500,19750,
           20000,20500,21000,21500,22000,22500,23000,23500,24000,24500]
          | to_entries
          | map(select(.value != 25000) | {instalmentNumber: (.key + 1), amount: .value})
        ),
        payout: {monthNumber: (.key + 1), amount: .value},
        difference: {auctionDiscount: (500000 - .value)},
        benchmark: $benchmark,
        valuationDate: $firstDate,
        mirrAssumptions: {fundingRate: $funding, reinvestmentRate: $reinvestment}
      }' |
    while IFS= read -r payload; do
      curl --fail-with-body -sS -H 'Content-Type: application/json' --data-binary "$payload" \
        "${WEALTHLENS_URL:-http://127.0.0.1:8080}/api/v1/public/finances/chits/monthly" || exit 1
      printf '\n'
    done |
    jq -se --argjson benchmark "$benchmark" '
      def row:
        {payoutDate, xnpv, xnpvStatus, conditional, warnings,
         prize: .totals.totalCashReceived, net: .totals.nominalNet,
         xirr, annualizedScenarioReturn: .mirr};

      if length == 19 then
        {
          benchmark: $benchmark,
          valuationDate: .[0].valuationDate,
          ranked: (map(select(.conditional == false and .xnpvStatus == "AVAILABLE"))
                   | sort_by(-.xnpv, .payoutDate) | map(row)),
          provisional: map(select(.conditional) | row),
          unavailable: map(select(.conditional == false and .xnpvStatus != "AVAILABLE") | row)
        }
      else
        error("expected 19 subscriber scenarios")
      end'
)
```

With the example dates and rates, the final payout has the highest XNPV of **₹20,925.20** and a dated MIRR of about **11.74%**.
Month 15 has zero nominal gain, an XNPV of **−₹11,002.44**, and a dated MIRR of about **6.01%**.

**Refusals (400):**

| When | Message | Where |
|---|---|---|
| `calculationType` missing | "Field 'calculationType' must not be null" | `FinanceRequest.java:13`; `CallerMistakeIntegrationTest` |
| `stepUpFrequency` missing | "Field 'stepUpFrequency' must not be null" | `StepUpSIPRequest.java:20`; `CallerMistakeIntegrationTest` |
| `initialAmount`, `months` or `targetAmount` 0 or below, or `stepUpRate` below 0 | "Field 'months' must be greater than 0", … "must be greater than or equal to 0" | `StepUpSIPRequest.java:15` – `:25`; `StepUpSIPRequestTest`, `FinancesIntegrationTest` |
| the solve does not settle in 100 steps, or reaches a rate that is not a number | "The rate could not be found for these amounts: the solve did not settle" | `StepUpSIPCalculator.java:58` – `:67`; `StepUpSIPCalculatorTest` |
| `calculationType` `NONE` | "Invalid calculation type" | `FinancesService.java:25` |
| EMI or total: principal < 0, rate < 0, or term ≤ 0 | "Principal amount must be non-negative", "Rate of interest must be non-negative", "Time period must be greater than zero" | `FinancesService.java:98` – `:108` |
| principal: EMI ≤ 0, rate < 0, or term ≤ 0 | "EMI amount must be greater than zero", and the two above | `FinancesService.java:109` – `:119` |
| term: principal ≤ 0, EMI ≤ 0, rate < 0, or EMI ≤ principal × monthly rate (the loan never ends) | "Principal amount must be greater than zero", "EMI amount must be greater than zero", "Rate of interest must be non-negative", "EMI must be greater than principal times monthly rate" | `FinancesService.java:120` – `:133` |
| chit: the count disagrees with the duration | "The instalment count 20 does not agree with the duration 18 months" | `ChitMonthlyCalculator.instalmentCount`; `ChitMonthlyCalculatorTest` |
| chit: a duplicate or out-of-range override, or an over-target credit or offset | "…two overrides…", "…outside 1..20", "…exceeds its planned amount" | `ChitMonthlyCalculator`; `ChitMonthlyCalculatorTest` |
| chit: a payout naming both a month and a date, or neither | "The payout needs exactly one of a month number or an explicit date" | `ChitMonthlyCalculator.payoutDate`; `ChitMonthlyCalculatorTest` |
| chit: a benchmark at or below −100% | "The benchmark must be above -100%, but was -1" | `ChitMonthlyCalculator.xnpv`; `ChitMonthlyIntegrationTest` |
| chit: a missing MIRR rate or a MIRR rate at or below −100% | Field validation names the missing or invalid rate | `ChitMonthlyRequest.MirrAssumptions`; `ChitMonthlyIntegrationTest` |
| chit: the payout and its components above the prize basis | "The payout and its components (…) exceed the prize basis …" | `ChitMonthlyCalculator.requireWithinPrize`; `ChitMonthlyCalculatorTest` |
| chit: a negative discount, a deferred receipt on or before the primary payout, or an offset before it | Invalid settlement input | `ChitMonthlyCalculatorTest` |

## 4. Stored data

None. The package has no `@Document`, and neither service holds a repository.

## 5. Behaviour

For `/calculate`, monthly rate r = `rateOfInterest` / (12 × 100) (`FinancesService.java:85`).

| Type | What is computed | Where |
|---|---|---|
| `EMI` | P·r·(1+r)^n / ((1+r)^n − 1); with r = 0, P / n. **Rounded up** to a whole rupee | `FinancesService.java:29` – `:34`, `:82` – `:94` |
| `TOTAL_AMOUNT` | the unrounded EMI × n | `FinancesService.java:36` – `:40` |
| `PRINCIPAL_AMOUNT` | EMI·((1+r)^n − 1) / (r·(1+r)^n); with r = 0, EMI × n. Rounded to the paisa | `FinancesService.java:42` – `:60` |
| `TIME_PERIOD` | n = ln(EMI / (EMI − P·r)) / ln(1 + r); with r = 0, P / EMI. **Rounded up** to whole months | `FinancesService.java:62` – `:80` |
| `RATE_OF_INTEREST` | annual percent from principal, EMI and months, by bisection over 0–100% monthly, rounded to four decimals | `FinancesService.java:20–23`, `LoanTerms.java` |

**Step-up SIP** (`StepUpSIPCalculator.java:12` – `:93`):
- **Future value of a monthly rate m.** Each month's SIP grows for the months left, including its own. The SIP steps up by `stepUpRate` at the
  start of each period of `stepUpFrequency` months, from the second period on (`:77` – `:93`).
- **Solving for m.** Newton–Raphson from 0.01, or from −0.05 when the target is below the total paid in (`:16` – `:17`). The derivative is
  taken over a 0.0001 step (`:70` – `:75`). It stops when two guesses differ by less than 0.00001 (`:13`, `:51` – `:65`); after 100
  iterations, or at a rate that is not a number, it is refused (`:58` – `:67`, W-371a).
- **The answer.** The monthly rate and (1 + m)^12 − 1, each as a percent with two decimals (`:20` – `:26`).

### Worked examples (by hand)

**EMI**, P = ₹1,00,000 at 12% for 12 months:
1. r = 12 / 1200 = 0.01.
2. (1.01)^12 = 1.12682503.
3. EMI = 1,00,000 × 0.01 × 1.12682503 / 0.12682503 = 1,126.82503 / 0.12682503 = 8,884.88.
4. Rounded up: **₹8,885**. This is `FinancesServiceTest.calculateEmi_when1Lac12Percent12Mo_returns8885` (`FinancesServiceTest.java:21`).

**Step-up SIP**, ₹1,000 a month for 2 months, no step-up (`stepUpRate` 0, `MONTHLY`), target ₹2,030.10:
1. FV(m) = 1,000(1+m)^2 + 1,000(1+m).
2. At m = 0.01: 1,020.10 + 1,010.00 = 2,030.10, which is the target.
3. So the answer is `monthlyRate` **1.00** and `annualRate` (1.01^12 − 1) × 100 = 12.68 → **12.68**.

`StepUpSIPCalculatorTest` asserts three cases worked the same way (one payment, a monthly and a quarterly step-up; `plans/W-380a.md` (tag docs-history-m6) §5).

## 6. Configuration

None: no `@ConfigurationProperties` and no `app.*` key is read in the package.

## 7. Tests

| Class | What it covers |
|---|---|
| `src/test/java/com/thiru/wealthlens/portfolio/calculator/service/FinancesServiceTest.java` (12) | each calculation type with and without interest, and the `NONE` and too-low-EMI refusals |
| `LoanCalculatorTest` | payment schedules, inverse questions, comparisons, refusals and principal reconciliation |
| `SIPCalculatorTest` | compounding, goal contributions and raises |
| `FinancesIntegrationTest` | legacy calculations, public loan comparisons, SIP projection and missing-field ProblemDetail |
| `CallerMistakeIntegrationTest` (2 cases) | the two required fields (W-365) |
| `src/test/java/com/thiru/wealthlens/portfolio/calculator/service/StepUpSIPCalculatorTest.java` (4) | three rates worked by hand, and the refusal of a solve that does not settle (W-371a) |
| `src/test/java/com/thiru/wealthlens/portfolio/calculator/dto/StepUpSIPRequestTest.java` (2) | the SIP's field checks (W-371a) |
| `src/test/java/com/thiru/wealthlens/portfolio/calculator/chit/ChitMonthlyCalculatorTest.java` (24) | the four independent reference cases, calendar anchors, irregular amounts, settlement, dated receipts, XNPV boundaries and MIRR with and without complete settlement |
| `src/test/java/com/thiru/wealthlens/portfolio/calculator/chit/ChitXirrTest.java` (10) | investment and financing labels, a cancelled first cash-flow day, zero and extreme rates, long cash-flow intervals and the mixed, one-sign and thin-data statuses |
| `src/test/java/com/thiru/wealthlens/portfolio/calculator/chit/ChitMirrTest.java` (5) | annualization, same-day netting, both assumptions, one-sign flows and numerical overflow |
| `src/test/java/com/thiru/wealthlens/shared/util/money/RupeeAmountTest.java` (8) | paise exactness, value equality, the rounding boundary and the size limit |
| `src/test/java/com/thiru/wealthlens/integration/portfolio/ChitMonthlyIntegrationTest.java` (10 cases) | `/chits/monthly` through the app with reference totals, a conditional gap, XIRR labels, the optional MIRR result and validation |

`FinancesIntegrationTest` also sends `months` 0 to `/interest-rate`.

## 8. Known gaps

None. W-371's five (untested figures, a dead method, unchecked inputs, an unsettled solve answered, the collection's body) were closed by
W-371a (D-1123).

## 9. Not covered here

- How a zone and module prefix are added to a path, and the error format: `shared` (W-358c1, W-359a).
- Request validation in general: `plans/W-358d4.md` (tag `docs-history-m3`).
