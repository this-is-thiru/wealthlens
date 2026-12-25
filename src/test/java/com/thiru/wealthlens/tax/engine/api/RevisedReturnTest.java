package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.Declaration;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.rules.id.DeclarationCode;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.ReturnKind;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.tax.engine.test.Fixtures;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A return revised after it was furnished (1961 ss.139(5), 234-I; 2025 ss.263(5), 428(b); W-631): its kind and last day, its fee on
 * the form, and the regime it may use. Lateness stays the first return's.
 */
class RevisedReturnTest {

    private static final String NEW = "NEW_TAX_REGIME";
    private static final String OLD = "FIRST_SCHEDULE_RATES";
    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(TaxYearId.of(2025), TaxYearId.of(2026))));
    private static final TaxCalculator CALCULATOR = new TaxCalculator(LAW);

    /** Anand, nothing paid, due on 31 July: first furnished on {@code first} under {@code firstRegime}, revised on {@code revised} if given. */
    private static EngineInputs filed(int year, String regime, LocalDate first, LocalDate revised, String firstRegime, boolean director) {
        TaxYearId taxYear = TaxYearId.of(year);
        EngineInputs anand = Fixtures.anand();
        Map<DeclarationCode, Declaration> answers = new HashMap<>();
        LAW.declarations(taxYear).forEach(question -> answers.put(new DeclarationCode(question.code()),
                "AMOUNT".equals(question.answerKind()) ? new Declaration.Amount(Money.ZERO)
                        : new Declaration.YesNo(director && question.code().equals("DIRECTOR_IN_COMPANY"))));
        return new EngineInputs(taxYear, new RegimeCode(regime), TemporalContext.forTaxYear(taxYear, LocalDate.of(year + 2, 6, 1)),
                anand.entered(), anand.assessee(), anand.family(), anand.ledgers(), anand.elections(), anand.capitalGains(),
                new FilingFacts(LocalDate.of(year + 1, 7, 31), Optional.of(first), List.of(), Money.ZERO, List.of(), answers,
                        Optional.empty(), Optional.ofNullable(revised)
                                .map(day -> new FilingFacts.RevisedReturn(day, new RegimeCode(firstRegime)))));
    }

    private static Money amountAt(ItrFormChoice choice, String cell) {
        return choice.cells().stream().filter(one -> one.cell().equals(cell)).findFirst().orElseThrow().amount().orElseThrow();
    }

    @ParameterizedTest(name = "first {0}, revised {1}, director {2}: {3}, late fee {4}, revision fee {5}")
    @CsvSource({
        // Total income 5,64,000 under the old regime, above 5,00,000: 5,000 from 1-1-2027, nil before
        "2026-07-20, 2027-01-10, false, ITR-1, 0, 5000", "2026-07-20, 2026-12-31, false, ITR-1, 0, 0",
        "2026-07-20, 2027-01-10, true, ITR-2, 0, 5000",
        // s.139(5) takes in a return furnished late, whose own fee stays; 31-3-2027 is the last day
        "2026-09-15, 2027-03-31, false, ITR-1, 5000, 5000"})
    void chooseForm_whenARevisedReturnIsInTime_choosesTheFormAndFillsBothFees(LocalDate first, LocalDate revised, boolean director,
            String form, String lateFee, String revisionFee) {
        // When
        ItrFormChoice choice = CALCULATOR.chooseForm(filed(2025, OLD, first, revised, OLD, director), new ReturnKind("S139_5"));

        // Then
        assertThat(choice.form()).contains(form);
        assertThat(amountAt(choice, "FEE_234F")).isEqualTo(Money.of(lateFee));
        assertThat(amountAt(choice, "FEE_234I")).isEqualTo(Money.of(revisionFee));
        Money interestAndFees = Stream.of("INTEREST_234A", "INTEREST_234B", "INTEREST_234C", "FEE_234F", "FEE_234I")
                .map(cell -> amountAt(choice, cell)).reduce(Money.ZERO, Money::plus);
        // ITR-1 D11 and ITR-2 B-TTI 13e, 14 each add the revision fee
        assertThat(director ? amountAt(choice, "INTEREST_AND_FEE") : amountAt(choice, "TOTAL_TAX_FEE_AND_INTEREST")
                .minus(amountAt(choice, "TAX_AND_CESS"))).isEqualTo(interestAndFees);
        if (director) {
            assertThat(amountAt(choice, "TOTAL_LIABILITY")).isEqualTo(amountAt(choice, "TAX_LIABILITY").plus(interestAndFees));
        }
    }

    @ParameterizedTest(name = "TY {0}, first {1}, revised {2}: {3}")
    @CsvSource(delimiter = ';', value = {
        "2025; 2026-07-20; 2027-04-01; S139_5; The last day for S139_5 was 2027-03-31, and this return was furnished on 2027-04-01. Only"
                + " an updated return is left",
        "2025; 2026-07-20; ; S139_5; S139_5 is for a return revised after it was furnished, and this one was not. If it was, enter the day",
        "2025; 2026-07-20; 2026-09-01; S139_1; S139_1 is for a return furnished by 2026-07-31, the day it is due, and this return is"
                + " revised. Ask for S139_5",
        "2025; 2026-09-15; 2026-10-01; S139_4; S139_4 is for a return furnished after 2026-07-31, the day it is due, and this return is"
                + " revised. Ask for S139_5",
        // The first return was itself too late, so it cannot be revised either
        "2025; 2027-01-05; 2027-02-01; S139_5; The last day for S139_4 was 2026-12-31, and this return was furnished on 2027-01-05",
        // Twelve months from the end of the tax year
        "2026; 2027-07-20; 2028-03-31; S263_5; No form is offered yet for a revised return of 2026-27",
        "2026; 2027-07-20; 2028-04-01; S263_5; The last day for S263_5 was 2028-03-31, and this return was furnished on 2028-04-01"})
    void chooseForm_whenARevisedReturnHasNoForm_saysWhy(int year, LocalDate first, LocalDate revised, String kind, String says) {
        // Given
        EngineInputs inputs = filed(year, NEW, first, revised, NEW, false);

        // When / Then
        assertThatThrownBy(() -> CALCULATOR.chooseForm(inputs, new ReturnKind(kind))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith(says);
    }

    @ParameterizedTest(name = "TY {0}, first {1} on {2}: {3} open {4}")
    @CsvSource({
        "2025, 07-20, FIRST_SCHEDULE_RATES, FIRST_SCHEDULE_RATES, true", "2026, 07-20, FIRST_SCHEDULE_RATES, FIRST_SCHEDULE_RATES, true",
        "2025, 07-20, NEW_TAX_REGIME, FIRST_SCHEDULE_RATES, false", "2026, 07-20, NEW_TAX_REGIME, FIRST_SCHEDULE_RATES, false",
        "2025, 08-01, FIRST_SCHEDULE_RATES, FIRST_SCHEDULE_RATES, false", "2025, 07-20, FIRST_SCHEDULE_RATES, NEW_TAX_REGIME, true"})
    void choiceMissed_whenTheReturnIsRevised_keepsOnlyAnOldRegimeChosenInTime(int year, String first, String firstRegime, String regime,
            boolean open) {
        // Given
        EngineInputs inputs = filed(year, regime, LocalDate.parse((year + 1) + "-" + first), LocalDate.of(year + 1, 9, 1), firstRegime, false);

        // When / Then
        assertThat(LAW.choiceMissed(inputs).isEmpty()).isEqualTo(open);
        assertThat(CALCULATOR.compareRegimes(inputs).priced()).extracting(RegimeComparison.Priced::regime)
                .hasSize(regime.equals(OLD) && !open ? 1 : 2);
    }

    @Test
    void choiceMissed_whenTheFirstReturnUsedTheNewRegime_saysSo() {
        // When / Then
        assertThat(LAW.choiceMissed(filed(2025, OLD, LocalDate.of(2026, 7, 20), LocalDate.of(2026, 9, 1), NEW, false)).orElseThrow())
                .startsWith("FIRST_SCHEDULE_RATES had to be chosen in a return furnished by 2026-07-31")
                .endsWith("the first return used NEW_TAX_REGIME; nothing found lets a revised return change to it");
    }
}
