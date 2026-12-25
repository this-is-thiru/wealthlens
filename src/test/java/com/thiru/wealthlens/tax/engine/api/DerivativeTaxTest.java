package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CarriedBusinessLoss;
import com.thiru.wealthlens.tax.engine.input.CarriedSpeculationLoss;
import com.thiru.wealthlens.tax.engine.input.Declaration;
import com.thiru.wealthlens.tax.engine.input.DerivativeResult;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.IntradayTrade;
import com.thiru.wealthlens.tax.engine.input.LedgerSnapshot;
import com.thiru.wealthlens.tax.engine.input.OtherSourceItem;
import com.thiru.wealthlens.tax.engine.input.OtherSourceKind;
import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.ReturnKind;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.test.Fixtures;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The tax on futures and options, from the result entered to the bill, on the shipped packs (W-622a). Every figure is worked by
 * hand in {@code docs/taxplanning-build/plans/W-622.md}: a salary of 20,00,000 after the 75,000 standard deduction, whose tax is
 * 2,00,000 with 4 % cess on it, the next 4,00,000 being taxed at 25 %.
 */
class DerivativeTaxTest {

    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(TaxYearId.of(2025), TaxYearId.of(2026))));
    private static final TaxCalculator CALCULATOR = new TaxCalculator(LAW);

    /** 3,00,000 before charges of 20,000 on two brokers' reports: 2,80,000. */
    private static final List<DerivativeResult> PROFIT = List.of(
            new DerivativeResult("ZERODHA", Money.of("350000"), Map.of("BROKERAGE", Money.of("9000"), "STT", Money.of("6000"))),
            new DerivativeResult("FYERS", Money.of("-50000"), Map.of("BROKERAGE", Money.of("5000"))));

    /** 2,90,000 lost before charges of 10,000: 3,00,000. */
    private static final List<DerivativeResult> LOSS = List.of(
            new DerivativeResult("ZERODHA", Money.of("-290000"), Map.of("EXCHANGE_TXN", Money.of("10000"))));

    /**
     * One year's income and losses.
     *
     * @param intraday the intraday trades' profit, or as a negative amount their loss; nil for no trade
     */
    private record Year(int start, List<DerivativeResult> derivatives, String intraday, String interest,
            Map<TaxYearId, CarriedSpeculationLoss> intradayLosses, Map<TaxYearId, CarriedBusinessLoss> businessLosses) {

        static Year of(int start, List<DerivativeResult> derivatives, String intraday, String interest) {
            return new Year(start, derivatives, intraday, interest, Map.of(), Map.of());
        }

        EngineInputs inputs(Optional<LocalDate> furnishedOn) {
            TaxYearId taxYear = TaxYearId.of(start);
            EngineInputs plain = Fixtures.salaried("2075000", "0", List.of(), Optional.empty());
            Money profit = Money.of(intraday);
            List<IntradayTrade> trades = profit.equals(Money.ZERO) ? List.of() : List.of(new IntradayTrade("RELIANCE",
                    LocalDate.of(start, 8, 3), Money.of("1000000").plus(profit), Money.of("1000000"), List.of()));
            EnteredFacts entered = Fixtures.withDerivatives(plain.entered(), derivatives.toArray(DerivativeResult[]::new))
                    .withOtherSourceItems(List.of(new OtherSourceItem(OtherSourceKind.OTHER_INTEREST, Money.of(interest), Money.ZERO,
                            Money.ZERO, Money.ZERO, false, Optional.empty(), Money.ZERO)));
            LedgerSnapshot none = LedgerSnapshot.empty();
            LedgerSnapshot ledgers = new LedgerSnapshot(none.leaveTravelByBlock(), none.deductionAllowedIn(),
                    none.retirementAllowedBefore(), none.housePropertyLossCarriedForward(), none.educationLoanInterestFirstYear(),
                    none.capitalLossCarriedForward(), intradayLosses, businessLosses, Map.of());
            return new EngineInputs(taxYear, new RegimeCode("NEW_TAX_REGIME"), TemporalContext.forTaxYear(taxYear, taxYear.startsOn()),
                    entered, plain.assessee(), plain.family(), ledgers, plain.elections(),
                    new CapitalGainsInput(List.of(), Instant.parse("2026-04-15T10:00:00Z"), "run-1", Map.of(), List.of(), trades),
                    new FilingFacts(LocalDate.of(start + 1, 7, 31), furnishedOn, List.of(), Money.ZERO, List.of(), answers(taxYear),
                            Optional.empty(), Optional.empty()));
        }

        ComputedTax compute() {
            return CALCULATOR.compute(inputs(Optional.empty()));
        }
    }

    /** Every question answered no or nil. */
    private static Map<DeclarationCode, Declaration> answers(TaxYearId year) {
        Map<DeclarationCode, Declaration> answers = new HashMap<>();
        LAW.declarations(year).forEach(question -> answers.put(new DeclarationCode(question.code()),
                "AMOUNT".equals(question.answerKind()) ? new Declaration.Amount(Money.ZERO) : new Declaration.YesNo(false)));
        return answers;
    }

    private static void assertTax(ComputedTax tax, String totalIncome, String bill) {
        assertThat(tax.figures().totalIncome()).isEqualTo(Money.of(totalIncome));
        assertThat(tax.figures().bill()).isEqualTo(Money.of(bill));
    }

    /** The last measure the rule states is what it leaves to later years; nothing where it states none. */
    private static Optional<Money> leftBy(ComputedTax tax, String rule) {
        return tax.workings().trace().stream().filter(step -> step.rule().equals(rule) && step.kind().equals("MEASURE"))
                .reduce((earlier, later) -> later).flatMap(step -> step.out());
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void compute_whenDerivativesMakeAProfit_taxesItAtSlabRatesLessItsCharges(int year) {
        // When
        ComputedTax tax = Year.of(year, PROFIT, "0", "0").compute();

        // Then — case 1: 2,80,000 at 25 % = 70,000; 2,70,000 + 4 % (10,800)
        assertTax(tax, "2280000", "280800");
        assertThat(tax.workings().notices()).extracting(ComputedTax.Notice::message)
                .anyMatch(message -> message.contains("turnover of your futures and options"))
                .anyMatch(message -> message.contains("other expenses"))
                .noneMatch(message -> message.contains("Intraday share trades"));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void compute_whenDerivativesMakeALoss_setsItOffAgainstAllButSalaryAndCarriesTheRest(int year) {
        // When
        ComputedTax tax = Year.of(year, LOSS, "49000", "120000").compute();

        // Then — case 2: 3,00,000 − 49,000 − 1,20,000 = 1,31,000 carried; the bill of the salary alone
        assertTax(tax, "2000000", "208000");
        assertThat(leftBy(tax, "SETOFF-CARRIED-BUSINESS")).contains(Money.of("131000"));
        assertThat(tax.workings().trace()).filteredOn(step -> step.rule().equals("SETOFF-BUSINESS"))
                .extracting(step -> step.out().orElseThrow()).containsExactly(Money.of("49000"), Money.of("120000"));
        // Without the loss: 1,69,000 more at 25 % = 42,250; 2,42,250 + 4 % (9,690)
        assertTax(Year.of(year, List.of(), "49000", "120000").compute(), "2169000", "251940");
    }

    @ParameterizedTest(name = "TY {0}, {2} from {1}, in time {3}: income {4}, bill {5}")
    @CsvSource({
        // Case 3: 2,80,000 − 1,31,000 = 1,49,000 at 25 % = 37,250; 2,37,250 + 4 % (9,490)
        "2026, 2025, 131000, true, 2149000, 246740", "2025, 2024, 131000, true, 2149000, 246740",
        // the eighth year after 2018-19 is 2026-27, the last that may use it
        "2026, 2018, 131000, true, 2149000, 246740", "2026, 2017, 131000, true, 2280000, 280800",
        "2025, 2017, 131000, true, 2149000, 246740", "2025, 2016, 131000, true, 2280000, 280800",
        "2026, 2025, 131000, false, 2280000, 280800",
    })
    void compute_whenABusinessLossIsBroughtForward_setsItOffWithinItsYears(int year, int arose, String loss, boolean inTime,
            String totalIncome, String bill) {
        // When
        ComputedTax tax = new Year(year, PROFIT, "0", "0", Map.of(), carried(arose, loss, inTime)).compute();

        // Then
        assertTax(tax, totalIncome, bill);
    }

    private static Map<TaxYearId, CarriedBusinessLoss> carried(int arose, String loss, boolean inTime) {
        return Map.of(TaxYearId.of(arose), new CarriedBusinessLoss(Money.of(loss), Money.ZERO, inTime));
    }

    @Test
    void compute_whenOnlyIntradayTradesMakeAProfit_aBroughtForwardBusinessLossReducesIt() {
        // When
        ComputedTax tax = new Year(2026, List.of(), "49000", "0", Map.of(), carried(2025, "30000", true)).compute();

        // Then — s.112(1): any business; 19,000 at 25 % = 4,750; 2,04,750 + 4 % (8,190)
        assertTax(tax, "2019000", "212940");
    }

    @Test
    void compute_whenBothLossesAreBroughtForward_usesTheIntradayLossFirst() {
        // Given — intraday 49,000 and futures and options 2,80,000, against 40,000 and 3,00,000 brought in
        Year both = new Year(2026, PROFIT, "49000", "0",
                Map.of(TaxYearId.of(2025), new CarriedSpeculationLoss(Money.of("40000"), Money.ZERO, true)),
                carried(2025, "300000", true));

        // When
        ComputedTax tax = both.compute();

        // Then — 49,000 − 40,000 = 9,000; 2,80,000 + 9,000 taken of 3,00,000 leaves 11,000, and no intraday loss is left
        assertTax(tax, "2000000", "208000");
        assertThat(leftBy(tax, "SETOFF-CARRIED-BUSINESS")).contains(Money.of("11000"));
        assertThat(leftBy(tax, "SETOFF-CARRIED-SPECULATION")).isEmpty();
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void compute_whenIntradayTradesLoseBesideAProfit_keepsTheIntradayLossApart(int year) {
        // When
        ComputedTax tax = Year.of(year, PROFIT, "-40000", "0").compute();

        // Then — case 4: 2,80,000 stays whole (2025 s.113(1); 1961 s.73(1)), and 40,000 is carried for intraday profit only
        assertTax(tax, "2280000", "280800");
        assertThat(leftBy(tax, "SETOFF-CARRIED-SPECULATION")).contains(Money.of("40000"));
    }

    @Test
    void compute_whenAnIntradayLossIsBroughtForward_doesNotReduceDerivativesProfit() {
        // When
        ComputedTax tax = new Year(2026, PROFIT, "0", "0",
                Map.of(TaxYearId.of(2025), new CarriedSpeculationLoss(Money.of("40000"), Money.ZERO, true)), Map.of()).compute();

        // Then
        assertTax(tax, "2280000", "280800");
        assertThat(leftBy(tax, "SETOFF-CARRIED-SPECULATION")).contains(Money.of("40000"));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void compute_whenTheReturnIsLate_carriesNoBusinessLoss(int year) {
        // When
        ComputedTax tax = CALCULATOR.compute(Year.of(year, LOSS, "49000", "120000")
                .inputs(Optional.of(LocalDate.of(year + 1, 8, 1))));

        // Then — case 5: the set-off of the year stands, and nothing is left for later (2025 s.121; 1961 s.80)
        assertTax(tax, "2000000", "208000");
        assertThat(leftBy(tax, "SETOFF-CARRIED-BUSINESS")).contains(Money.ZERO);
    }

    @Test
    void compute_whenAChargeNoRowCovers_isRefusedNamingIt() {
        // Given
        List<DerivativeResult> results = List.of(new DerivativeResult("FYERS", Money.of("100"), Map.of("NEW_FEE", Money.of("5"))));

        // When / Then
        assertThatThrownBy(() -> Year.of(2026, results, "0", "0").compute()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("The charge NEW_FEE on futures and options");
    }

    @ParameterizedTest(name = "TY {0}")
    @CsvSource({"2025, S139_1, 2026-08-31", "2026, S263_1, 2027-08-31"})
    void chooseForm_whenTheYearHasDerivativesOnly_choosesTheBusinessFormAndItsDueDate(int year, String kind, LocalDate due) {
        // Given
        EngineInputs inputs = Year.of(year, PROFIT, "0", "0").inputs(Optional.empty());

        // When / Then — Finance Act, 2026 ss.5(a), 66(a): business income without an audit, 31 August
        assertThat(CALCULATOR.chooseForm(inputs, new ReturnKind(kind)).form()).contains("ITR-3");
        assertThat(CALCULATOR.compute(inputs).workings().notices()).extracting(ComputedTax.Notice::message)
                .anyMatch(message -> message.contains("By law this return is due on " + due));
    }
}
