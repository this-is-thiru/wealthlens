package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Charge;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.ChargeSide;
import com.thiru.wealthlens.tax.engine.input.CarriedSpeculationLoss;
import com.thiru.wealthlens.tax.engine.input.Declaration;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.IntradayTrade;
import com.thiru.wealthlens.tax.engine.input.LedgerSnapshot;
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
 * The tax on intraday share trades, from the inputs to the bill, on the shipped packs (W-448, D-1553), and a loss kept to them (W-620, D-1554). Every figure is worked
 * by hand in {@code docs/taxplanning-build/plans/W-448.md (tag docs-history-m6)}: a salary of 20,00,000 after the 75,000 standard deduction, and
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

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void compute_whenTheYearsTradesEndInALoss_leavesTheSalaryWholeAndCarriesTheLoss(int year) {
        // When — 9,52,000 − 10,00,000 − 1,000 = −49,000
        ComputedTax tax = CALCULATOR.compute(salaried(year, trade(year, "952000", CHARGES)));

        // Then — the bill of the salary alone, and 49,000 carried (2025 s.113(1), (2); 1961 s.73(1), (2))
        assertThat(tax.figures().totalIncome()).isEqualTo(Money.of("2000000"));
        assertThat(tax.figures().bill()).isEqualTo(Money.of("208000"));
        assertThat(tax.workings().trace()).filteredOn(step -> step.rule().equals("SETOFF-CARRIED-SPECULATION"))
                .singleElement().satisfies(step -> assertThat(step.out()).contains(Money.of("49000")));
    }

    @ParameterizedTest(name = "TY {0}, {2} from {1}, in time {3}: bill {4}, left {5}")
    @CsvSource({
        // 49,000 − 30,000 = 19,000 at 25 % = 4,750; 2,04,750 + 4 % (8,190)
        "2026, 2025, 30000, true, 212940, 0",
        // the fourth year after 2022-23 is 2026-27, the last that may use it; 2021-22's ran out a year before
        "2026, 2022, 30000, true, 212940, 0",
        "2026, 2021, 30000, true, 220740, 30000",
        "2025, 2021, 30000, true, 212940, 0",
        "2025, 2020, 30000, true, 220740, 30000",
        // no return filed in time: not carried at all (2025 s.121; 1961 s.80)
        "2026, 2025, 30000, false, 220740, 0",
        // 60,000 takes all 49,000 and leaves 11,000
        "2026, 2025, 60000, true, 208000, 11000",
    })
    void compute_whenAnIntradayLossIsBroughtForward_setsItOffWithinItsYears(int year, int arose, String loss, boolean inTime,
            String bill, String left) {
        // Given
        EngineInputs inputs = carrying(salaried(year, trade(year, "1050000", CHARGES)),
                Map.of(TaxYearId.of(arose), new CarriedSpeculationLoss(Money.of(loss), Money.ZERO, inTime)));

        // When
        ComputedTax tax = CALCULATOR.compute(inputs);

        // Then — what is left, or lapsed, is the last line the ledger's row writes
        assertThat(tax.figures().bill()).isEqualTo(Money.of(bill));
        List<ComputedTax.Step> lines = tax.workings().trace().stream()
                .filter(step -> step.rule().equals("SETOFF-CARRIED-SPECULATION") && step.kind().equals("MEASURE")).toList();
        assertThat(lines).extracting(step -> step.out().orElseThrow())
                .containsExactlyElementsOf(left.equals("0") && inTime ? List.of() : List.of(Money.of(left)));
    }

    @Test
    void compute_whenThereIsACarriedIntradayLossAndNoTrade_leavesOtherIncomeAlone() {
        // Given
        EngineInputs inputs = carrying(salaried(2026),
                Map.of(TaxYearId.of(2025), new CarriedSpeculationLoss(Money.of("30000"), Money.ZERO, true)));

        // When / Then
        assertThat(CALCULATOR.compute(inputs).figures().bill()).isEqualTo(Money.of("208000"));
    }

    @Test
    void compute_whenOneTradeLosesAndAnotherGains_takesTheYearTogether() {
        // When — 49,000 less a second trade's 30,000 loss = 19,000, at 25 % = 4,750; 2,04,750 + 4 % (8,190)
        ComputedTax tax = CALCULATOR.compute(salaried(2026, trade(2026, "1050000", CHARGES), trade(2026, "970000", List.of())));

        // Then
        assertThat(tax.figures().bill()).isEqualTo(Money.of("212940"));
    }

    @ParameterizedTest(name = "TY {0}, sold for {1}")
    // A profit, a loss, and a sale 1,000 above the purchase that the 1,000 of deductible charges brings to nil
    @CsvSource({"2025, 1050000", "2026, 1050000", "2025, 952000", "2026, 952000", "2025, 1001000", "2026, 1001000"})
    void chooseForm_whenThereAreIntradayTrades_choosesItr3(int year, String soldFor) {
        // Given — every question answered no or nil
        EngineInputs inputs = answered(salaried(year, trade(year, soldFor, CHARGES)));

        // When
        ItrFormChoice choice = CALCULATOR.chooseForm(inputs, new ReturnKind(year == 2025 ? "S139_1" : "S263_1"));

        // Then — the other two bar business income; 2025-26's schedules are filled (Itr3SchedulesTest), 2026-27's form is not located
        assertThat(choice.form()).contains("ITR-3");
        assertThat(choice.verdicts()).filteredOn(verdict -> !verdict.form().equals("ITR-3"))
                .hasSize(2).allMatch(verdict -> verdict.standing().equals("INELIGIBLE") && !verdict.reasons().isEmpty());
        assertThat(choice.furnishing()).containsExactly("DIGITAL_SIGNATURE", "ELECTRONIC_VERIFICATION_CODE", "ELECTRONIC_WITH_ITR_V");
        assertThat(choice.cells().isEmpty()).isEqualTo(year == 2026);
    }

    @ParameterizedTest(name = "TY {0}")
    @ValueSource(ints = {2025, 2026})
    void chooseForm_whenTheAccountsMustBeAudited_doesNotOpenItrV(int year) {
        // Given
        EngineInputs inputs = declaring(salaried(year, trade(year, "1050000", CHARGES)), "ACCOUNTS_AUDIT_REQUIRED",
                Optional.of(new Declaration.YesNo(true)));

        // When
        ItrFormChoice choice = CALCULATOR.chooseForm(inputs, new ReturnKind(year == 2025 ? "S139_1" : "S263_1"));

        // Then — r.12(3) Table Sl. 1(a) as substituted in 2024; r.164(12) Table Sl. 2
        assertThat(choice.form()).contains("ITR-3");
        assertThat(choice.furnishing()).containsExactly("DIGITAL_SIGNATURE", "ELECTRONIC_VERIFICATION_CODE");
    }

    @Test
    void chooseForm_whenTheAuditIsUnanswered_waitsForItOnlyWhereThereAreTrades() {
        // When
        ItrFormChoice traded = CALCULATOR.chooseForm(declaring(salaried(2026, trade(2026, "1050000", CHARGES)),
                "ACCOUNTS_AUDIT_REQUIRED", Optional.empty()), new ReturnKind("S263_1"));
        ItrFormChoice untraded = CALCULATOR.chooseForm(declaring(salaried(2026), "ACCOUNTS_AUDIT_REQUIRED", Optional.empty()),
                new ReturnKind("S263_1"));

        // Then
        assertThat(traded.form()).isEmpty();
        assertThat(traded.message().orElseThrow()).contains("ACCOUNTS_AUDIT_REQUIRED").contains("ITR-3");
        assertThat(untraded.form()).contains("ITR-1");
    }

    @ParameterizedTest(name = "TY {0}, trades {1}, audit {2}, stated {3}: {4}")
    @CsvSource(nullValues = "-", value = {
        // Finance Act, 2026 ss.5(a), 66(a): business income 31 August, with an audit 31 October; anyone else 31 July
        "2025, true, false, 2026-07-31, on 2026-08-31;", "2026, true, false, 2027-07-31, on 2027-08-31;",
        "2025, true, false, 2026-08-31, -", "2026, true, false, 2027-08-31, -",
        "2025, true, true, 2026-08-31, on 2026-10-31;", "2026, true, true, 2027-08-31, on 2027-10-31;",
        "2025, true, true, 2026-10-31, -", "2026, true, true, 2027-10-31, -",
        "2025, true, -, 2026-07-31, 'on 2026-08-31 or 2026-10-31, depending on ACCOUNTS_AUDIT_REQUIRED,'",
        "2026, true, -, 2027-08-31, 'on 2027-08-31 or 2027-10-31, depending on ACCOUNTS_AUDIT_REQUIRED,'",
        "2025, false, -, 2026-07-31, -", "2026, false, -, 2027-07-31, -",
        "2025, false, -, 2026-08-31, on 2026-07-31;", "2026, false, true, 2027-08-31, on 2027-07-31;"})
    void compute_whenTheDueDateStatedIsNotTheLaws_saysTheLawsDate(int year, boolean traded, Boolean audited, LocalDate stated,
            String expected) {
        // Given
        EngineInputs inputs = traded ? salaried(year, trade(year, "1050000", CHARGES)) : salaried(year);
        FilingFacts filing = filed(stated, Optional.empty(), Money.ZERO, audited == null ? Map.of()
                : Map.of(new DeclarationCode("ACCOUNTS_AUDIT_REQUIRED"), new Declaration.YesNo(audited)));

        // When
        List<String> said = CALCULATOR.compute(filing(inputs, filing)).workings().notices().stream()
                .filter(notice -> notice.relatedRules().contains("RETURN-DUE-DATE")).map(ComputedTax.Notice::message).toList();

        // Then
        if (expected == null) {
            assertThat(said).isEmpty();
        } else {
            assertThat(said).singleElement().asString().contains("By law this return is due " + expected)
                    .contains("the draft states " + stated);
        }
    }

    @ParameterizedTest(name = "stated {0}: {1} payable")
    @CsvSource({"2027-07-31, 5000", "2027-08-31, 0"})
    void compute_whenFurnishedInAugustWithTrades_chargesTheFeeByTheDateStated(LocalDate stated, String payable) {
        // Given — 2,12,250 + cess 8,490 = 2,20,740, all deducted at source, so no interest; furnished 20-8-2027
        EngineInputs inputs = filing(salaried(2026, trade(2026, "1050000", CHARGES)), filed(stated,
                Optional.of(LocalDate.of(2027, 8, 20)), Money.of("220740"),
                Map.of(new DeclarationCode("ACCOUNTS_AUDIT_REQUIRED"), new Declaration.YesNo(false))));

        // When
        ComputedTax tax = CALCULATOR.compute(inputs);

        // Then — s.428(a): 5,000 above 5,00,000 of income
        assertThat(tax.figures().bill()).isEqualTo(Money.of("220740"));
        assertThat(tax.figures().finalAmount()).isEqualTo(Money.of(payable));
    }

    private static FilingFacts filed(LocalDate due, Optional<LocalDate> furnishedOn, Money taxAtSource,
            Map<DeclarationCode, Declaration> answers) {
        return new FilingFacts(due, furnishedOn, List.of(), taxAtSource, List.of(), answers, Optional.empty(), Optional.empty());
    }

    private static EngineInputs filing(EngineInputs inputs, FilingFacts filing) {
        return new EngineInputs(inputs.taxYear(), inputs.regime(), inputs.temporal(), inputs.entered(), inputs.assessee(),
                inputs.family(), inputs.ledgers(), inputs.elections(), inputs.capitalGains(), filing);
    }

    private static EngineInputs carrying(EngineInputs inputs, Map<TaxYearId, CarriedSpeculationLoss> losses) {
        LedgerSnapshot none = LedgerSnapshot.empty();
        return new EngineInputs(inputs.taxYear(), inputs.regime(), inputs.temporal(), inputs.entered(), inputs.assessee(),
                inputs.family(), new LedgerSnapshot(none.leaveTravelByBlock(), none.deductionAllowedIn(),
                        none.retirementAllowedBefore(), none.housePropertyLossCarriedForward(),
                        none.educationLoanInterestFirstYear(), none.capitalLossCarriedForward(), losses, Map.of(), Map.of()),
                inputs.elections(), inputs.capitalGains(), inputs.filing());
    }

    /** The year's answered return seen on {@code asOf}, due 31 July and furnished on {@code furnishedOn}, null where it is not yet. */
    private static EngineInputs furnished(int year, boolean traded, LocalDate asOf, LocalDate furnishedOn) {
        EngineInputs inputs = answered(traded ? salaried(year, trade(year, "1050000", CHARGES)) : salaried(year));
        FilingFacts filed = inputs.filing();
        return new EngineInputs(inputs.taxYear(), inputs.regime(), TemporalContext.forTaxYear(inputs.taxYear(), asOf), inputs.entered(),
                inputs.assessee(), inputs.family(), inputs.ledgers(), inputs.elections(), inputs.capitalGains(),
                new FilingFacts(filed.dueDate(), Optional.ofNullable(furnishedOn), filed.advanceTaxPaid(), filed.taxAtSource(),
                        filed.selfAssessmentPaid(), filed.declarations(), Optional.empty(), Optional.empty()));
    }

    @ParameterizedTest(name = "TY {0}, traded {1}, seen {2}, furnished {3}: {4} takes {5}")
    @CsvSource({
        // 1961 s.139(1) by the due date, s.139(4) after it; the three forms print both (Gazette 2026/271423, 271435, 271436)
        "2025, false, 2026-12-23, 2026-07-31, S139_1, ITR-1", "2025, false, 2026-12-23, 2026-08-01, S139_4, ITR-1",
        "2025, true, 2026-12-23, 2026-07-31, S139_1, ITR-3", "2025, true, 2026-12-23, 2026-08-01, S139_4, ITR-3",
        "2025, false, 2026-07-31, , S139_1, ITR-1", "2025, false, 2026-08-01, , S139_4, ITR-1",
        "2026, false, 2027-12-01, 2027-07-31, S263_1, ITR-1",
        // 1961 s.139(4): the last day is 31-12-2026, and one furnished by then keeps its form when read later
        "2025, false, 2026-12-31, , S139_4, ITR-1", "2025, true, 2027-02-01, 2026-12-31, S139_4, ITR-3",
        // An answer to a notice turns on no due day
        "2025, false, 2026-12-23, 2026-08-01, S148, ITR-1", "2026, false, 2027-12-01, 2027-08-01, S280, ITR-1"})
    void chooseForm_whenTheKindFitsTheDayItIsFurnished_choosesTheForm(int year, boolean traded, LocalDate asOf, LocalDate furnishedOn,
            String kind, String form) {
        // When
        ItrFormChoice choice = CALCULATOR.chooseForm(furnished(year, traded, asOf, furnishedOn), new ReturnKind(kind));

        // Then
        assertThat(choice.form()).contains(form);
        assertThat(choice.returnKind()).isEqualTo(kind);
    }

    @ParameterizedTest(name = "TY {0}, seen {1}, furnished {2}: {3}")
    @CsvSource(delimiter = ';', value = {
        "2025; 2026-12-23; 2026-08-01; S139_1; S139_1 is for a return furnished by 2026-07-31, the day it is due, and this return was"
                + " furnished on 2026-08-01. Ask for S139_4",
        "2025; 2026-08-01; ; S139_1; S139_1 is for a return furnished by 2026-07-31, the day it is due, and this return was not"
                + " furnished by 2026-08-01, so it is late; if it was, enter the day. Ask for S139_4",
        "2025; 2026-12-23; 2026-07-31; S139_4; S139_4 is for a return furnished after 2026-07-31, the day it is due, and this return is"
                + " not late. Ask for S139_1",
        "2026; 2027-12-01; 2027-08-01; S263_1; S263_1 is for a return furnished by 2027-07-31, the day it is due, and this return was"
                + " furnished on 2027-08-01. No form is offered yet for a late return of 2026-27",
        "2026; 2027-12-01; 2027-08-01; S263_4; No form is offered yet for a late return of 2026-27",
        "2025; 2027-01-01; ; S139_4; The last day for S139_4 was 2026-12-31, and this return was not furnished by 2027-01-01; if it"
                + " was, enter the day. Only an updated return is left, which this app does not cover",
        "2025; 2027-02-01; 2027-01-01; S139_4; The last day for S139_4 was 2026-12-31, and this return was furnished on 2027-01-01. Only",
        "2025; 2027-02-01; 2027-01-01; S139_1; S139_1 is for a return furnished by 2026-07-31, the day it is due, and this return was"
                + " furnished on 2027-01-01. The last day for S139_4 was 2026-12-31",
        // 2025 s.263(4): nine months from the end of the tax year
        "2026; 2027-12-31; ; S263_4; No form is offered yet for a late return of 2026-27",
        "2026; 2028-01-01; ; S263_4; The last day for S263_4 was 2027-12-31, and this return was not furnished by 2028-01-01; if it",
        "2026; 2026-12-23; ; S263_4; S263_4 is for a return furnished after 2027-07-31, the day it is due, and this return is not late."
                + " Ask for S263_1"})
    void chooseForm_whenTheKindDoesNotFitTheDayItIsFurnished_isRefusedNamingTheRightKind(int year, LocalDate asOf, LocalDate furnishedOn,
            String kind, String says) {
        // Given
        EngineInputs inputs = furnished(year, false, asOf, furnishedOn);

        // When / Then
        assertThatThrownBy(() -> CALCULATOR.chooseForm(inputs, new ReturnKind(kind))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith(says);
    }

    private static EngineInputs answered(EngineInputs inputs) {
        return declaring(inputs, "ACCOUNTS_AUDIT_REQUIRED", Optional.of(new Declaration.YesNo(false)));
    }

    /** Every question answered no or nil, but {@code code}, answered as given or left unanswered. */
    private static EngineInputs declaring(EngineInputs inputs, String code, Optional<Declaration> answer) {
        Map<DeclarationCode, Declaration> answers = new HashMap<>();
        LAW.declarations(inputs.taxYear()).forEach(question -> answers.put(new DeclarationCode(question.code()),
                "AMOUNT".equals(question.answerKind()) ? new Declaration.Amount(Money.ZERO) : new Declaration.YesNo(false)));
        answers.remove(new DeclarationCode(code));
        answer.ifPresent(given -> answers.put(new DeclarationCode(code), given));
        FilingFacts filed = inputs.filing();
        return new EngineInputs(inputs.taxYear(), inputs.regime(), inputs.temporal(), inputs.entered(), inputs.assessee(),
                inputs.family(), inputs.ledgers(), inputs.elections(), inputs.capitalGains(),
                new FilingFacts(filed.dueDate(), filed.furnishedOn(), filed.advanceTaxPaid(), filed.taxAtSource(),
                        filed.selfAssessmentPaid(), answers, Optional.empty(), Optional.empty()));
    }
}
