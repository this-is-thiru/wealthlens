package com.thiru.wealthlens.taxengine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.taxengine.input.CapitalGainsInput;
import com.thiru.wealthlens.taxengine.input.CapitalGainsInput.Charge;
import com.thiru.wealthlens.taxengine.input.CapitalGainsInput.ChargeSide;
import com.thiru.wealthlens.taxengine.input.Declaration;
import com.thiru.wealthlens.taxengine.input.EngineInputs;
import com.thiru.wealthlens.taxengine.input.FilingFacts;
import com.thiru.wealthlens.taxengine.input.IntradayTrade;
import com.thiru.wealthlens.taxengine.rules.id.DeclarationCode;
import com.thiru.wealthlens.taxengine.rules.id.RegimeCode;
import com.thiru.wealthlens.taxengine.rules.id.ReturnKind;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxengine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.taxengine.rules.timeline.ShippedRulePacks;
import com.thiru.wealthlens.taxengine.test.Fixtures;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The tax on intraday share trades, from the inputs to the bill, on the shipped packs (W-448, D-1553). Every figure is worked
 * by hand in {@code docs/taxplanning-build/plans/W-448.md}: a salary of 20,00,000 after the 75,000 standard deduction, and
 * shares bought for 10,00,000 and sold the same day for 10,50,000 with charges of 1,000, of which securities transaction
 * tax 262.
 */
class IntradayTradeTaxTest {

    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(TaxYearId.of(2025), TaxYearId.of(2026))));
    private static final TaxCalculator CALCULATOR = new TaxCalculator(LAW);

    private static final List<Charge> CHARGES = List.of(
            new Charge(ChargeSide.ACQUISITION, "BROKERAGE", Money.of("300")),
            new Charge(ChargeSide.TRANSFER, "BROKERAGE", Money.of("300")),
            new Charge(ChargeSide.TRANSFER, "GST", Money.of("138")),
            new Charge(ChargeSide.TRANSFER, "STT", Money.of("262")));

    private static EngineInputs salaried(int year, IntradayTrade... trades) {
        TaxYearId taxYear = TaxYearId.of(year);
        EngineInputs plain = Fixtures.salaried("2075000", "0", List.of(), Optional.empty());
        CapitalGainsInput gains = new CapitalGainsInput(List.of(), Instant.parse("2026-04-15T10:00:00Z"), "run-1", Map.of(),
                List.of(), List.of(trades));
        return new EngineInputs(taxYear, new RegimeCode("NEW_TAX_REGIME"), TemporalContext.forTaxYear(taxYear, taxYear.startsOn()),
                plain.entered(), plain.assessee(), plain.family(), plain.ledgers(), plain.elections(), gains,
                FilingFacts.notYetFurnished(LocalDate.of(year + 1, 7, 31)));
    }

    private static IntradayTrade trade(int year, String soldFor, List<Charge> charges) {
        return new IntradayTrade("RELIANCE", LocalDate.of(year, 8, 3), Money.of(soldFor), Money.of("1000000"), charges);
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void compute_whenIntradayTradesMakeAProfit_taxesItAtSlabRatesLessItsCharges(int year) {
        // When
        ComputedTax without = CALCULATOR.compute(salaried(year));
        ComputedTax with = CALCULATOR.compute(salaried(year, trade(year, "1050000", CHARGES)));

        // Then — 20,000 + 40,000 + 60,000 + 80,000 = 2,00,000, cess 4 % = 8,000
        assertThat(without.figures().bill()).isEqualTo(Money.of("208000"));
        // 10,50,000 − 10,00,000 − 1,000 = 49,000 more, at 25 % = 12,250; 2,12,250 + 4 % (8,490)
        assertThat(with.figures().totalIncome()).isEqualTo(Money.of("2049000"));
        assertThat(with.figures().bill()).isEqualTo(Money.of("220740"));
        assertThat(with.workings().notices()).extracting(ComputedTax.Notice::message)
                .anyMatch(message -> message.contains("form for business income"));
    }

    @Test
    void compute_whenAChargeWasEnteredByHand_doesNotDeductIt() {
        // Given — 1,000 with no code beside the same trade's charges
        List<Charge> charges = List.of(new Charge(ChargeSide.TRANSFER, "MISC", Money.of("1000")));

        // When / Then — 50,000 stays whole
        assertThat(CALCULATOR.compute(salaried(2026, trade(2026, "1050000", charges))).figures().totalIncome())
                .isEqualTo(Money.of("2050000"));
    }

    @Test
    void compute_whenAChargeNoRowCovers_isRefusedNamingIt() {
        // Given
        EngineInputs inputs = salaried(2026, trade(2026, "1050000",
                List.of(new Charge(ChargeSide.TRANSFER, "NEW_FEE", Money.of("5")))));

        // When / Then
        assertThatThrownBy(() -> CALCULATOR.compute(inputs)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("The charge NEW_FEE on intraday trades");
    }

    @Test
    void compute_whenTheYearsTradesEndInALoss_isRefusedNamingTheItem() {
        // Given — 9,52,000 − 10,00,000 − 1,000 = −49,000
        EngineInputs inputs = salaried(2026, trade(2026, "952000", CHARGES));

        // When / Then
        assertThatThrownBy(() -> CALCULATOR.compute(inputs)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("end in a loss").hasMessageContaining("W-620");
    }

    @Test
    void compute_whenOneTradeLosesAndAnotherGains_takesTheYearTogether() {
        // When — 49,000 less a second trade's 30,000 loss = 19,000, at 25 % = 4,750; 2,04,750 + 4 % (8,190)
        ComputedTax tax = CALCULATOR.compute(salaried(2026, trade(2026, "1050000", CHARGES), trade(2026, "970000", List.of())));

        // Then
        assertThat(tax.figures().bill()).isEqualTo(Money.of("212940"));
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void chooseForm_whenThereAreIntradayTrades_offersNeitherItr1NorItr2(int year) {
        // Given — every question answered no or nil
        EngineInputs inputs = answered(salaried(year, trade(year, "1050000", CHARGES)));

        // When
        ItrFormChoice choice = CALCULATOR.chooseForm(inputs, new ReturnKind(year == 2025 ? "S139_1" : "S263_1"));

        // Then — both forms bar business income
        assertThat(choice.form()).isEmpty();
        assertThat(choice.verdicts()).noneMatch(verdict -> verdict.standing().equals("ELIGIBLE"));
    }

    private static EngineInputs answered(EngineInputs inputs) {
        Map<DeclarationCode, Declaration> answers = new HashMap<>();
        LAW.declarations(inputs.taxYear()).forEach(question -> answers.put(new DeclarationCode(question.code()),
                "AMOUNT".equals(question.answerKind()) ? new Declaration.Amount(Money.ZERO) : new Declaration.YesNo(false)));
        FilingFacts filed = inputs.filing();
        return new EngineInputs(inputs.taxYear(), inputs.regime(), inputs.temporal(), inputs.entered(), inputs.assessee(),
                inputs.family(), inputs.ledgers(), inputs.elections(), inputs.capitalGains(),
                new FilingFacts(filed.dueDate(), filed.furnishedOn(), filed.advanceTaxPaid(), filed.taxAtSource(),
                        filed.selfAssessmentPaid(), answers, Optional.empty()));
    }
}
