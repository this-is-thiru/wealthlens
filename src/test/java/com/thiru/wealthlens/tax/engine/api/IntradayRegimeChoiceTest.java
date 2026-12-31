package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Charge;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.ChargeSide;
import com.thiru.wealthlens.tax.engine.input.EducationLoanInterest;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.EnteredFacts;
import com.thiru.wealthlens.tax.engine.input.ExercisedRegimeOption;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.IntradayTrade;
import com.thiru.wealthlens.tax.engine.input.LedgerSnapshot;
import com.thiru.wealthlens.tax.engine.input.RegimeElectionSnapshot;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.regime.ElectionState;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.test.Fixtures;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The regimes open to a person with intraday trades (2025 s.202(4); 1961 s.115BAC(6); W-082e, D-1559), on the shipped packs.
 * Figures by hand in {@code docs/taxplanning-build/plans/W-082e.md (tag docs-history-m6)}: a salary of 15,75,000, 49,000 of intraday profit and, where
 * said, 6,00,000 of education-loan interest, which only the old regime deducts.
 */
class IntradayRegimeChoiceTest {

    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(TaxYearId.of(2025), TaxYearId.of(2026))));
    private static final TaxCalculator CALCULATOR = new TaxCalculator(LAW);
    private static final String NEW = "NEW_TAX_REGIME";
    private static final String OLD = "FIRST_SCHEDULE_RATES";
    private static final Map<RegimeCode, ExercisedRegimeOption> NEVER = Map.of();

    private static Map<RegimeCode, ExercisedRegimeOption> chosen(int year, Integer withdrawn) {
        return Map.of(new RegimeCode(OLD), new ExercisedRegimeOption(TaxYearId.of(year),
                Optional.ofNullable(withdrawn).map(TaxYearId::of)));
    }

    /** The case's inputs under the new regime; {@code soldFor} null for a year without a trade. */
    private static EngineInputs inputs(int year, boolean loan, String soldFor, Map<RegimeCode, ExercisedRegimeOption> options) {
        TaxYearId taxYear = TaxYearId.of(year);
        EngineInputs plain = Fixtures.salaried("1575000", "0", List.of(), Optional.empty());
        List<EducationLoanInterest> loans = loan ? List.of(new EducationLoanInterest(Money.of("600000"), taxYear)) : List.of();
        EnteredFacts entered = new EnteredFacts(plain.entered().employments(), List.of(), List.of(), List.of(), Optional.empty(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), Optional.empty(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), loans, List.of(), Optional.empty(), Optional.empty(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                Optional.empty(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        List<IntradayTrade> trades = soldFor == null ? List.of() : List.of(new IntradayTrade("RELIANCE", LocalDate.of(year, 8, 3),
                Money.of(soldFor), Money.of("1000000"), List.of(new Charge(ChargeSide.TRANSFER, "BROKERAGE", Money.of("1000")))));
        LedgerSnapshot none = LedgerSnapshot.empty();
        return new EngineInputs(taxYear, new RegimeCode(NEW), TemporalContext.forTaxYear(taxYear, taxYear.startsOn()), entered,
                plain.assessee(), plain.family(), new LedgerSnapshot(none.leaveTravelByBlock(), none.deductionAllowedIn(),
                        none.retirementAllowedBefore(), none.housePropertyLossCarriedForward(), none.educationLoanInterestFirstYear(),
                        none.capitalLossCarriedForward(), none.speculationLossCarriedForward(), Map.of(), options),
                plain.elections(), new CapitalGainsInput(List.of(), Instant.parse("2026-04-15T10:00:00Z"), "run-1", Map.of(), List.of(), trades),
                FilingFacts.notYetFurnished(LocalDate.of(year + 1, 7, 31)));
    }

    /** The inputs seen on {@code asOf}, the return furnished on {@code furnishedOn}, null where it is not yet. */
    private static EngineInputs seen(EngineInputs inputs, LocalDate asOf, LocalDate furnishedOn) {
        FilingFacts filing = inputs.filing();
        return new EngineInputs(inputs.taxYear(), inputs.regime(), TemporalContext.forTaxYear(inputs.taxYear(), asOf), inputs.entered(),
                inputs.assessee(), inputs.family(), inputs.ledgers(), inputs.elections(), inputs.capitalGains(),
                new FilingFacts(filing.dueDate(), Optional.ofNullable(furnishedOn), filing.advanceTaxPaid(), filing.taxAtSource(),
                        filing.selfAssessmentPaid(), filing.declarations(), filing.refundGrantedOn(), Optional.empty()));
    }

    private static RegimeComparison.Priced priced(String regime, String bill) {
        return new RegimeComparison.Priced(regime, Money.of(bill));
    }

    private static RegimeStanding standing(RegimeComparison comparison, String regime) {
        return comparison.standings().stream().filter(one -> one.regime().equals(regime)).findFirst().orElseThrow();
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void compareRegimes_whenOldWasNeverChosen_pricesBothAndSaysOldBinds(int year) {
        // When
        RegimeComparison comparison = CALCULATOR.compareRegimes(inputs(year, true, "1050000", NEVER));

        // Then — new: 15,49,000 is 20,000 + 40,000 + 52,350 = 1,12,350, cess 4,494; old: 9,74,000 is 12,500 + 94,800 =
        // 1,07,300, cess 4,292
        assertThat(comparison.priced()).containsExactly(priced(NEW, "116844"), priced(OLD, "111592"));
        assertThat(comparison.chosen()).isEqualTo(OLD);
        assertThat(standing(comparison, OLD).standing()).isEqualTo(RegimeStanding.Kind.OPEN);
        assertThat(standing(comparison, OLD).says().orElseThrow()).contains("also applies to later years")
                .doesNotContain("This app records");
        assertThat(standing(comparison, NEW)).isEqualTo(new RegimeStanding(NEW, RegimeStanding.Kind.OPEN, Optional.empty()));
    }

    @ParameterizedTest(name = "TY {0}, loan {1}: chosen {2}, old {3}")
    @CsvSource({"2025, true, FIRST_SCHEDULE_RATES, 111592", "2026, true, FIRST_SCHEDULE_RATES, 111592",
        // Old without the loan: 15,74,000 is 12,500 + 1,00,000 + 1,72,200 = 2,84,700, cess 11,388
        "2025, false, NEW_TAX_REGIME, 296088", "2026, false, NEW_TAX_REGIME, 296088"})
    void compareRegimes_whenOldWasChosenBefore_continuesItAndOpensNewByWithdrawal(int year, boolean loan, String cheapest, String old) {
        // When
        EngineInputs inputs = inputs(year, loan, "1050000", chosen(2024, null));
        RegimeComparison comparison = CALCULATOR.compareRegimes(inputs);

        // Then
        assertThat(comparison.priced()).containsExactly(priced(OLD, old), priced(NEW, "116844"));
        assertThat(comparison.chosen()).isEqualTo(cheapest);
        assertThat(standing(comparison, OLD).standing()).isEqualTo(RegimeStanding.Kind.CONTINUING);
        assertThat(standing(comparison, OLD).says().orElseThrow()).contains("chosen for 2024-25");
        assertThat(standing(comparison, NEW).standing()).isEqualTo(RegimeStanding.Kind.BY_WITHDRAWAL);
        assertThat(standing(comparison, NEW).says().orElseThrow()).contains("Withdrawals allowed in all: 1");
        assertThat(LAW.standingRegime(inputs)).isEqualTo(new RegimeCode(OLD));
    }

    @ParameterizedTest(name = "TY {0}, sold for {1}")
    @CsvSource({"2025, 1050000", "2026, 1050000", "2026, 952000"})
    void compareRegimes_whenOldWasWithdrawnBefore_pricesOnlyNew(int year, String soldFor) {
        // Given — a year that ends in a loss is still a year with business income
        EngineInputs inputs = inputs(year, true, soldFor, chosen(2023, 2024));

        // When
        RegimeComparison comparison = CALCULATOR.compareRegimes(inputs);

        // Then
        assertThat(comparison.priced()).extracting(RegimeComparison.Priced::regime).containsExactly(NEW);
        assertThat(standing(comparison, OLD).standing()).isEqualTo(RegimeStanding.Kind.BARRED);
        assertThat(standing(comparison, OLD).says().orElseThrow()).contains("withdrawn for 2024-25");
        assertThat(CALCULATOR.regimeElection(inputs)).isEmpty();
        assertThatThrownBy(() -> CALCULATOR.compute(inputs.under(new RegimeCode(OLD)))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot be chosen again");
    }

    @Test
    void compareRegimes_whenTheYearHasNoIntradayTrade_isAFreeChoiceWhateverCameBefore() {
        // When
        EngineInputs inputs = inputs(2026, true, null, chosen(2024, 2025));
        RegimeComparison comparison = CALCULATOR.compareRegimes(inputs);

        // Then — RegimeElectionTest's figures
        assertThat(comparison.priced()).containsExactly(priced(NEW, "109200"), priced(OLD, "101400"));
        assertThat(comparison.standings()).allMatch(one -> one.standing() == RegimeStanding.Kind.OPEN && one.says().isEmpty());
        assertThat(LAW.standingRegime(inputs)).isEqualTo(new RegimeCode(NEW));
    }

    @Test
    void compareRegimes_whenOnlyTheAppsHistoryHoldsTheChoice_offersBothAndAsks() {
        // Given
        EngineInputs plain = inputs(2026, true, "1050000", NEVER);
        EngineInputs recorded = new EngineInputs(plain.taxYear(), plain.regime(), plain.temporal(), plain.entered(), plain.assessee(),
                plain.family(), plain.ledgers(), new RegimeElectionSnapshot(Map.of(new RegimeCode(OLD), ElectionState.IN_EFFECT),
                        Map.of()), plain.capitalGains(), plain.filing());

        // When
        RegimeComparison comparison = CALCULATOR.compareRegimes(recorded);

        // Then
        assertThat(comparison.priced()).hasSize(2);
        assertThat(standing(comparison, OLD).says().orElseThrow()).contains("This app records FIRST_SCHEDULE_RATES as chosen");
    }

    @ParameterizedTest(name = "TY {0}: {1} {2}")
    @CsvSource({"2025, PRESCRIBED_FORM, 10-IEA", "2026, IN_THE_RETURN,"})
    void regimeElection_whenThereIsBusinessIncome_namesTheVehicleForChoosingAndForWithdrawing(int year, String vehicle, String form) {
        // When
        List<RegimeElectionDue> choosing = CALCULATOR.regimeElection(inputs(year, true, "1050000", NEVER));
        List<RegimeElectionDue> withdrawing = CALCULATOR.regimeElection(inputs(year, false, "1050000", chosen(2024, null)));

        // Then — r.21AGA(1)(a), (2); Rules 2026 r.136
        Optional<LocalDate> due = Optional.of(LocalDate.of(year + 1, 7, 31));
        assertThat(choosing).containsExactly(new RegimeElectionDue(OLD, Optional.empty(), due, vehicle, Optional.ofNullable(form),
                Money.of("116844"), Money.of("111592")));
        assertThat(withdrawing).containsExactly(new RegimeElectionDue(NEW, Optional.of(OLD), due, vehicle, Optional.ofNullable(form),
                Money.of("296088"), Money.of("116844")));
    }

    @ParameterizedTest(name = "TY {0}, sold for {1}, seen {2}, furnished {3}: old open {4}")
    @CsvSource({
        // 1961 s.115BAC(6)(i), (ii) with r.21AGA(1): by the s.139(1) date, 31-7-2026 here
        "2025, 1050000, 2026-12-01, 2026-07-31, true", "2025, 1050000, 2026-12-01, 2026-08-01, false",
        "2025, , 2026-12-01, 2026-07-31, true", "2025, , 2026-12-01, 2026-08-01, false",
        // 2025 s.202(4)(a)(i), (b): by the s.263(1) date, 31-7-2027 here
        "2026, 1050000, 2027-12-01, 2027-07-31, true", "2026, 1050000, 2027-12-01, 2027-08-01, false",
        "2026, , 2027-12-01, 2027-07-31, true", "2026, , 2027-12-01, 2027-08-01, false",
        // Not furnished yet: open to the due date itself, missed the day after
        "2026, , 2027-07-31, , true", "2026, , 2027-08-01, , false",
        // A late day entered ahead of time is late too
        "2026, , 2026-11-06, 2027-08-20, false"})
    void compareRegimes_whenTheReturnIsLate_barsAFreshOldRegimeChoice(int year, String soldFor, LocalDate asOf, LocalDate furnishedOn,
            boolean open) {
        // Given
        EngineInputs inputs = seen(inputs(year, true, soldFor, NEVER), asOf, furnishedOn);

        // When
        RegimeComparison comparison = CALCULATOR.compareRegimes(inputs);

        // Then
        assertThat(comparison.priced()).extracting(RegimeComparison.Priced::regime)
                .containsExactlyElementsOf(open ? List.of(NEW, OLD) : List.of(NEW));
        assertThat(comparison.chosen()).isEqualTo(open ? OLD : NEW);
        assertThat(standing(comparison, OLD).standing()).isEqualTo(open ? RegimeStanding.Kind.OPEN : RegimeStanding.Kind.BARRED);
        assertThat(standing(comparison, NEW).standing()).isEqualTo(RegimeStanding.Kind.OPEN);
        assertThat(LAW.choiceMissed(inputs.under(new RegimeCode(OLD))).isPresent()).isEqualTo(!open);
        assertThat(LAW.choiceMissed(inputs)).isEmpty();
        assertThat(CALCULATOR.regimeElection(inputs)).hasSize(open ? 1 : 0);
    }

    @ParameterizedTest(name = "TY {0}")
    @CsvSource({"2025, 139(1), false", "2026, 263(1), true"})
    void choiceMissed_whenTheReturnIsLate_saysTheDayTheSectionAndWhatIsNotSettled(int year, String section, boolean unsettled) {
        // Given
        LocalDate due = LocalDate.of(year + 1, 7, 31);
        EngineInputs old = inputs(year, true, null, NEVER).under(new RegimeCode(OLD));

        // When
        String furnishedLate = LAW.choiceMissed(seen(old, due, due.plusDays(1))).orElseThrow();
        String notFurnished = LAW.choiceMissed(seen(old, due.plusDays(1), null)).orElseThrow();

        // Then
        assertThat(furnishedLate).contains("had to be chosen by " + due, "s." + section, "was furnished on " + due.plusDays(1));
        assertThat(notFurnished).contains("was not furnished by " + due.plusDays(1), "enter the day");
        assertThat(furnishedLate.contains("does not say outright")).isEqualTo(unsettled);
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void compareRegimes_whenTheReturnIsLateButOldWasChosenBefore_keepsIt(int year) {
        // Given
        LocalDate late = LocalDate.of(year + 1, 8, 1);
        EngineInputs inputs = seen(inputs(year, true, "1050000", chosen(2024, null)), late, late);

        // When
        RegimeComparison comparison = CALCULATOR.compareRegimes(inputs);

        // Then
        assertThat(standing(comparison, OLD).standing()).isEqualTo(RegimeStanding.Kind.CONTINUING);
        assertThat(LAW.choiceMissed(inputs.under(new RegimeCode(OLD)))).isEmpty();
        assertThat(LAW.standingRegime(inputs)).isEqualTo(new RegimeCode(OLD));
    }

    @Test
    void compareRegimes_whenAnEarlierChoiceDoesNotFitTheYear_isRefusedNamingIt() {
        // Given
        EngineInputs sameYear = inputs(2026, true, "1050000", chosen(2026, null));
        EngineInputs theDefault = inputs(2026, true, "1050000", Map.of(new RegimeCode(NEW),
                new ExercisedRegimeOption(TaxYearId.of(2024), Optional.empty())));

        // When / Then
        assertThatThrownBy(() -> CALCULATOR.compareRegimes(sameYear)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("enter only years before 2026-27");
        assertThatThrownBy(() -> CALCULATOR.compareRegimes(theDefault)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("NEW_TAX_REGIME is not a regime chosen by opting out");
        assertThatThrownBy(() -> chosen(2024, 2024)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("only for a later year");
    }
}
