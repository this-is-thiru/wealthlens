package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CarriedCapitalLoss;
import com.thiru.wealthlens.tax.engine.input.EmployerKind;
import com.thiru.wealthlens.tax.engine.input.Employment;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.LedgerSnapshot;
import com.thiru.wealthlens.tax.engine.input.RetirementEntry;
import com.thiru.wealthlens.tax.engine.input.RetirementPayment;
import com.thiru.wealthlens.tax.engine.input.SalaryComponent;
import com.thiru.wealthlens.tax.engine.input.Tenancy;
import com.thiru.wealthlens.tax.engine.input.UnusedCapitalLoss;
import com.thiru.wealthlens.tax.engine.rules.id.ComponentCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.temporal.DateRange;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.test.CapitalGainsHarness;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The year after the last one shipped, on the law on file (W-963), and the capital losses that go into it (W-964). */
class NextYearTest {

    private static final TaxYearId THIS_YEAR = TaxYearId.of(2026);
    private static final TaxYearId NEXT = TaxYearId.of(2027);
    private static final ShippedRulePacks PACKS = ShippedRulePacks.compile("rulepacks", Set.of(THIS_YEAR)).withLawCarriedAhead("rulepacks");
    private static final TaxLaw LAW = new TaxLaw(PACKS);
    private static final TaxCalculator CALCULATOR = new TaxCalculator(LAW);
    private static final NextYear NEXT_YEAR = new NextYear(PACKS);
    private static final LocalDate DUE = LocalDate.of(2027, 7, 31);

    private static EngineInputs year(EnteredFacts entered, Map<TaxYearId, CarriedCapitalLoss> brought, CapitalGainsInput gains, LocalDate asOf) {
        EngineInputs plain = NodeHarness.plainTaxpayer();
        LedgerSnapshot none = LedgerSnapshot.empty();
        LedgerSnapshot ledgers = new LedgerSnapshot(none.leaveTravelByBlock(), none.deductionAllowedIn(), none.retirementAllowedBefore(),
                none.housePropertyLossCarriedForward(), none.educationLoanInterestFirstYear(), brought);
        return new EngineInputs(THIS_YEAR, plain.regime(), TemporalContext.forTaxYear(THIS_YEAR, asOf), entered, plain.assessee(),
                plain.family(), ledgers, plain.elections(), gains, FilingFacts.notYetFurnished(DUE));
    }

    private static EnteredFacts pay(SalaryComponent... lines) {
        return EnteredFacts.none().withEmployments(List.of(new Employment(List.of(lines), false, EmployerKind.OTHER, false, Optional.empty())));
    }

    private static SalaryComponent line(String code, String amount) {
        return new SalaryComponent(new ComponentCode(code), Money.of(amount));
    }

    /** Listed shares held for two years, sold on 2 May 2026. */
    private static CapitalGainsInput longTermSale(String value, String cost) {
        CapitalGainsInput.SideVenue venue = new CapitalGainsInput.SideVenue(Optional.of("NSE"), Optional.of("DELIVERY"));
        return CapitalGainsHarness.inputOf(new CapitalGainsInput.Bucket(Money.of(value), Money.of(cost), List.of(),
                new CapitalGainsInput.BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(), LocalDate.of(2024, 5, 1),
                        LocalDate.of(2026, 5, 2), venue, venue, Map.of(), Optional.empty(), Optional.empty(),
                        CapitalGainsInput.DateBound.EXACT, "UNSTATED"),
                Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));
    }

    private static CarriedCapitalLoss loss(String shortTerm, String longTerm) {
        return new CarriedCapitalLoss(Money.of(shortTerm), Money.of(longTerm), Money.ZERO, Money.ZERO, true);
    }

    private static UnusedCapitalLoss left(int arose, String shortTerm, String longTerm, int lastUsableIn) {
        return new UnusedCapitalLoss(TaxYearId.of(arose), Money.of(shortTerm), Money.of(longTerm), TaxYearId.of(lastUsableIn));
    }

    @Test
    void calculator_whenTheNextYearHasNoLawYet_worksItOutOnThisYears() {
        // Given
        EngineInputs thisYear = year(pay(line("BASIC", "2000000")), Map.of(), NodeHarness.plainTaxpayer().capitalGains(), LocalDate.of(2026, 9, 21));

        // When
        EngineInputs next = NEXT_YEAR.inputs(thisYear, List.of(), thisYear.capitalGains());

        // Then — 20,00,000 − 75,000 = 19,25,000: 20,000 + 40,000 + 60,000 + 20 % of 3,25,000 = 1,85,000, with 4 % cess 1,92,400
        assertThat(NEXT_YEAR.calculator().compute(next).figures().bill()).isEqualTo(Money.of("192400"));
        assertThat(CALCULATOR.compute(thisYear).figures().bill()).isEqualTo(Money.of("192400"));
        assertThat(NEXT_YEAR.isEstimated(NEXT)).isTrue();
        assertThat(NEXT_YEAR.isEstimated(THIS_YEAR)).isFalse();
    }

    @Test
    void compute_whenTheYearHasNoLawYet_isStillRefusedEverywhereElse() {
        // Given
        EngineInputs thisYear = year(EnteredFacts.none(), Map.of(), NodeHarness.plainTaxpayer().capitalGains(), LocalDate.of(2026, 9, 21));
        EngineInputs next = NEXT_YEAR.inputs(thisYear, List.of(), thisYear.capitalGains());

        // When / Then
        assertThatThrownBy(() -> CALCULATOR.compute(next)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not available yet");
        assertThat(LAW.declarations(NEXT)).isEmpty();
        assertThat(PACKS.availableYears()).containsExactly(THIS_YEAR);
        assertThat(LAW.taxYears()).hasSize(1);
    }

    @Test
    void capitalLossesToCarry_whenLossesAreLeft_givesEachByTermWithItsLastYear() {
        // Given — a loss of TY 2018-19 may be used up to TY 2026-27, eight years on, so nothing of it goes further
        EngineInputs inputs = year(EnteredFacts.none(), Map.of(TaxYearId.of(2018), loss("0", "5000"), TaxYearId.of(2025), loss("10000", "50000")),
                longTermSale("70000", "100000"), LocalDate.of(2026, 9, 21));

        // When / Then
        assertThat(CALCULATOR.capitalLossesToCarry(inputs)).containsExactly(left(2025, "10000", "50000", 2033), left(2026, "0", "30000", 2034));
    }

    @Test
    void capitalLossesToCarry_whenAGainTakesPart_leavesTheRest() {
        // Given — a gain of 2,00,000 takes TY 2025-26's long-term loss first: 2,50,000 − 2,00,000 = 50,000, and none of the short-term one
        EngineInputs inputs = year(EnteredFacts.none(), Map.of(TaxYearId.of(2025), loss("10000", "250000")), longTermSale("300000", "100000"),
                LocalDate.of(2026, 9, 21));

        // When / Then
        assertThat(CALCULATOR.capitalLossesToCarry(inputs)).containsExactly(left(2025, "10000", "50000", 2033));
    }

    @Test
    void capitalLossesToCarry_whenTheReturnIsLate_leavesOutTheYearsOwn() {
        // Given
        EngineInputs inputs = year(EnteredFacts.none(), Map.of(TaxYearId.of(2025), loss("10000", "0")), longTermSale("70000", "100000"),
                DUE.plusDays(1));

        // When / Then
        assertThat(CALCULATOR.capitalLossesToCarry(inputs)).containsExactly(left(2025, "10000", "0", 2033));
    }

    @Test
    void inputs_whenSomethingHappenedOnce_leavesItOutAndMovesTheRestAYear() {
        // Given
        EnteredFacts entered = pay(line("BASIC", "1200000"), line("GRATUITY", "500000"))
                .withTenancies(List.of(new Tenancy(DateRange.between(LocalDate.of(2026, 4, 1), LocalDate.of(2027, 3, 31)), "ANY_OTHER_PLACE",
                        false, Money.of("240000"))));
        EnteredFacts retired = withRetirement(entered, RetirementPayment.of(0, new ComponentCode("GRATUITY"), RetirementEntry.OTHER_GRATUITY));
        EngineInputs thisYear = year(retired, Map.of(), NodeHarness.plainTaxpayer().capitalGains(), LocalDate.of(2026, 9, 21));

        // When
        EngineInputs next = NEXT_YEAR.inputs(thisYear, List.of(left(2026, "0", "30000", 2034)), thisYear.capitalGains());

        // Then
        assertThat(next.entered().employments()).singleElement()
                .satisfies(job -> assertThat(job.components()).containsExactly(line("BASIC", "1200000")));
        assertThat(next.entered().retirementPayments()).isEmpty();
        assertThat(next.entered().tenancies()).singleElement().satisfies(home -> {
            assertThat(home.occupiedFrom()).isEqualTo(LocalDate.of(2027, 4, 1));
            assertThat(home.occupiedUntil()).contains(LocalDate.of(2028, 3, 31));
        });
        assertThat(next.ledgers().capitalLossCarriedForward()).containsExactly(Map.entry(THIS_YEAR, loss("0", "30000")));
        assertThat(next.filing().dueDate()).isEqualTo(LocalDate.of(2028, 7, 31));
        assertThat(retired.heldOnce()).containsExactly("Pay on retiring or leaving a job");
        assertThat(entered.heldOnce()).isEmpty();
    }

    /** The facts with a retirement payment; EnteredFacts offers a {@code with…} for the lists the optimiser moves only. */
    private static EnteredFacts withRetirement(EnteredFacts entered, RetirementPayment payment) {
        try {
            var components = EnteredFacts.class.getRecordComponents();
            Object[] args = new Object[components.length];
            Class<?>[] types = new Class<?>[components.length];
            for (int i = 0; i < components.length; i++) {
                types[i] = components[i].getType();
                args[i] = "retirementPayments".equals(components[i].getName())
                        ? List.of(payment)
                        : components[i].getAccessor().invoke(entered);
            }
            return EnteredFacts.class.getDeclaredConstructor(types).newInstance(args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("EnteredFacts has no retirementPayments", e);
        }
    }
}
