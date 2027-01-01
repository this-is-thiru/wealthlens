package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Charge;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.ChargeSide;
import com.thiru.wealthlens.tax.engine.input.CarriedSpeculationLoss;
import com.thiru.wealthlens.tax.engine.input.Declaration;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.FamilySnapshot;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.IncomeOfAnother;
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

/**
 * ITR-3's boxes for a year of intraday trades, TY 2025-26 (W-627; Gazette 2026/271436 pp.83 – 132). Every figure is worked by
 * hand in {@code docs/taxplanning-build/plans/W-627.md (tag docs-history-m6)}: a salary of 20,00,000 after the 75,000 standard deduction, and shares
 * bought for 10,00,000 and sold the same day, with charges of 1,000.
 */
class Itr3SchedulesTest {

    private static final TaxYearId YEAR = TaxYearId.of(2025);
    private static final LocalDate DUE = LocalDate.of(2026, 8, 31);
    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(YEAR)));
    private static final TaxCalculator CALCULATOR = new TaxCalculator(LAW);

    @ParameterizedTest(name = "sold for {0}, {1} brought in, furnished {2}")
    @CsvSource({
        // 10,50,000 − 10,00,000 − 1,000 = 49,000; 20,00,000 + 49,000 = 20,49,000
        "1050000, 0, 2026-08-31, "
                + "BP.A.1=49000 BP.A.2a=49000 BP.B.39=49000 BP.B.42=49000 BP.D=49000 BP.E.ii.1=49000 "
                + "BP.E.ii.3=49000 CYLA.v.1=49000 CYLA.v.2=0 CYLA.v.4=0 CYLA.v.5=49000 BFLA.iv.1=49000 BFLA.iv.2=0 "
                + "BFLA.iv.5=49000 BFLA.xv.2=0 BFLA.xvi.5=2049000 CFL.xix.6=0 B-TI.1=2000000 B-TI.3ii=49000 "
                + "B-TI.3v=49000 B-TI.6=2049000 B-TI.10=2049000 B-TI.14=2049000",
        // 9,52,000 − 10,00,000 − 1,000 = −49,000, kept from the salary and carried forward
        "952000, 0, 2026-08-31, "
                + "BP.A.1=-49000 BP.A.2a=-49000 BP.B.39=-49000 BP.B.42=-49000 BP.D=-49000 BP.E.ii.1=0 BP.E.ii.3=0 "
                + "CYLA.v.1=0 CYLA.v.2=0 CYLA.v.4=0 CYLA.v.5=0 BFLA.iv.1=0 BFLA.iv.2=0 BFLA.iv.5=0 BFLA.xv.2=0 "
                + "BFLA.xvi.5=2000000 CFL.xix.6=49000 B-TI.1=2000000 B-TI.3ii=0 B-TI.3v=0 B-TI.6=2000000 "
                + "B-TI.10=2000000 B-TI.14=2000000",
        // the same loss on a late return is not carried forward (1961 s.80)
        "952000, 0, 2026-09-15, "
                + "BP.A.1=-49000 BP.A.2a=-49000 BP.B.39=-49000 BP.B.42=-49000 BP.D=-49000 BP.E.ii.1=0 BP.E.ii.3=0 "
                + "CYLA.v.1=0 CYLA.v.2=0 CYLA.v.4=0 CYLA.v.5=0 BFLA.iv.1=0 BFLA.iv.2=0 BFLA.iv.5=0 BFLA.xv.2=0 "
                + "BFLA.xvi.5=2000000 CFL.xix.6=0 B-TI.1=2000000 B-TI.3ii=0 B-TI.3v=0 B-TI.6=2000000 "
                + "B-TI.10=2000000 B-TI.14=2000000",
        // 49,000 − 30,000 = 19,000; 20,00,000 + 19,000 = 20,19,000
        "1050000, 30000, 2026-08-31, "
                + "BP.A.1=49000 BP.A.2a=49000 BP.B.39=49000 BP.B.42=49000 BP.D=49000 BP.E.ii.1=49000 "
                + "BP.E.ii.3=49000 CYLA.v.1=49000 CYLA.v.2=0 CYLA.v.4=0 CYLA.v.5=49000 BFLA.iv.1=49000 "
                + "BFLA.iv.2=30000 BFLA.iv.5=19000 BFLA.xv.2=30000 BFLA.xvi.5=2019000 CFL.xix.6=0 B-TI.1=2000000 "
                + "B-TI.3ii=49000 B-TI.3v=49000 B-TI.6=2049000 B-TI.10=2019000 B-TI.14=2019000",
        // 10,01,000 − 10,00,000 − 1,000 = 0
        "1001000, 0, 2026-08-31, "
                + "BP.A.1=0 BP.A.2a=0 BP.B.39=0 BP.B.42=0 BP.D=0 BP.E.ii.1=0 BP.E.ii.3=0 CYLA.v.1=0 CYLA.v.2=0 "
                + "CYLA.v.4=0 CYLA.v.5=0 BFLA.iv.1=0 BFLA.iv.2=0 BFLA.iv.5=0 BFLA.xv.2=0 BFLA.xvi.5=2000000 "
                + "CFL.xix.6=0 B-TI.1=2000000 B-TI.3ii=0 B-TI.3v=0 B-TI.6=2000000 B-TI.10=2000000 B-TI.14=2000000"})
    void chooseForm_whenThereAreIntradayTrades_fillsTheirBoxes(String soldFor, String brought, LocalDate furnishedOn, String boxes) {
        // When
        ItrFormChoice choice = choose(soldFor, brought, furnishedOn);

        // Then
        assertBoxes(choice, boxes);
    }

    @Test
    void chooseForm_whenAnEarlierLossIsSetOff_showsItAmongTheYearsTotals() {
        // When / Then — item 9, the earlier years' losses
        assertThat(at(choose("1050000", "30000", DUE), "B-TI.9").amount()).contains(Money.of("30000"));
    }

    @Test
    void chooseForm_whenTheFormDoesNotSayHow_leavesTheAccountsToThePersonWithANote() {
        // When
        ItrFormChoice choice = choose("1050000", "0", DUE);

        // Then — C1a: turnover is not defined; C2a: the result goes in one of two places, by whether books are kept
        assertThat(List.of("TA.12a", "PL.65.i")).allSatisfy(path -> {
            assertThat(at(choice, path).amount()).isEmpty();
            assertThat(at(choice, path).unavailableBecause().orElseThrow()).contains("does not say how intraday turnover is measured");
        });
        assertThat(List.of("TA.12b", "PL.65.ii-iv")).allSatisfy(path -> {
            assertThat(at(choice, path).amount()).isEmpty();
            assertThat(at(choice, path).unavailableBecause().orElseThrow()).contains("Schedule BP item 2a").contains("one place only");
        });
    }

    @Test
    void chooseForm_whenTheTaxIsDeductedAtSource_fillsTheSalaryAndTheTax() {
        // When — 2,20,740 deducted at source, filed on time
        ItrFormChoice choice = choose(inputs("1050000", "0", DUE, Money.of("220740"), List.of()), "S139_1");

        // Then — 20,000 + 40,000 + 60,000 + 80,000 + 25 % of 49,000 = 2,12,250; cess 4 % = 8,490; together 2,20,740
        assertBoxes(choice, "S.2=2075000 S.4=2075000 S.5=75000 S.5a=75000 S.6=2000000 B-TTI.2a=212250 B-TTI.2b=0 B-TTI.2c=0"
                + " B-TTI.2d=212250 B-TTI.2e=0 B-TTI.2f=212250 B-TTI.2g.iv=0 B-TTI.2h=8490 B-TTI.2i=220740 B-TTI.3=220740"
                + " B-TTI.6a=0 B-TTI.7=220740 B-TTI.8a=0 B-TTI.8b=0 B-TTI.8c=0 B-TTI.8d=0 B-TTI.8da=0 B-TTI.8e=0 B-TTI.9=220740"
                + " B-TTI.10e=220740 B-TTI.11=0 B-TTI.12=0 VI-A.4=0 EI.2.v=0 OS.6=0 HP.3=0");
    }

    @Test
    void chooseForm_whenListedSharesAreAlsoSold_fillsScheduleCgAtItr3sNumbers() {
        // Given — 3,00,000 for 2,40,000, held five months, so a gain of 60,000 taxed at 20 %
        EngineInputs inputs = inputs("1050000", "0", DUE, Money.ZERO, List.of(listedSharesSold()));

        // When
        ItrFormChoice choice = choose(inputs, "S139_1");

        // Then — 20,00,000 + 49,000 + 60,000 = 21,09,000; 2,12,250 + 12,000 = 2,24,250; cess 8,970; together 2,33,220
        assertBoxes(choice, "CG.A3.a=300000 CG.A3.b.i=240000 CG.A3.b.iv=240000 CG.A3.c=60000 CG.A3.e=60000 CG.A6.g=0 CG.A10=60000"
                + " CG.B4.c=0 CG.B9.e=0 CG.B13=0 CG.C1=60000 CG.E.8.ii=60000 CG.F.1.iii=60000 B-TI.14=2109000 B-TTI.2a=212250"
                + " B-TTI.2b=12000 B-TTI.2d=224250 B-TTI.2h=8970 B-TTI.2i=233220");
    }

    @ParameterizedTest(name = "furnished {0}: {1} carried forward")
    @CsvSource({"2026-08-31, 49000", "2026-09-15, 0"})
    void chooseForm_whenTheTradesEndInALoss_totalsTheLossesCarriedForward(LocalDate furnishedOn, String carried) {
        assertBoxes(choose("952000", "0", furnishedOn), "B-TI.18=" + carried);
    }

    @ParameterizedTest(name = "{0} is {1}")
    // The boxes ITR-3 prints at a number of its own (pp.92 – 132), against the cell ITR-2 prints elsewhere
    @CsvSource({"S.2a, SALARY_89A_RELIEF", "CG.A3.d, CG_A2_94_DISALLOWED", "CG.A6.e, CG_DEPRECIABLE_ASSETS", "CG.A6.g, CG_A5_GAIN",
        "CG.B4.a, CG_B3_LTCG_112A", "CG.B9.e, CG_B8_GAIN", "CG.other, CG_NOT_COMPUTED_WITH_BUSINESS",
        "OS.3a.i, OS_DEDUCTION_EXPENSES", "OS.3a.ii, OS_DEDUCTION_FAMILY_PENSION", "OS.3c, OS_DEDUCTION_DIVIDEND_INTEREST",
        "VI-A.o.i, DED_80GGC", "VI-A.p-v, DED_BUSINESS_INCOMES", "VI-A.w, DED_80QQB", "VI-A.x, DED_80RRB", "VI-A.3.i, DED_80TTA",
        "VI-A.3.ii, DED_80TTB", "VI-A.3.iii, DED_80U", "VI-A.3.iv, DED_80CCH", "VI-A.4, DEDUCTIONS_VI_A",
        "EI.2.iv, AGRICULTURAL_INCOME_UNDER_RULES", "EI.2.v, NET_AGRICULTURAL_INCOME_FOR_RATE", "B-TTI.1, MINIMUM_TAX_115JC",
        "B-TTI.2e, TAX_REBATE_87A", "B-TTI.4-5, CREDIT_115JD", "B-TTI.6b-6d, RELIEF_90_91", "B-TTI.8b, INTEREST_234B",
        "B-TTI.8d, FEE_234F", "B-TTI.8da, FEE_234I", "B-TTI.10a-10d, TAXES_PAID_BY_KIND"})
    void chooseForm_whenItr3HasItsOwnNumber_placesTheBoxThere(String path, String cell) {
        assertThat(at(choose("1050000", "0", DUE), path).cell()).isEqualTo(cell);
    }

    /** Each box, as path=rupees, holds its figure. */
    private static void assertBoxes(ItrFormChoice choice, String boxes) {
        assertThat(choice.form()).contains("ITR-3");
        assertThat(boxes.split(" ")).allSatisfy(box -> assertThat(at(choice, box.split("=")[0]).amount())
                .contains(Money.of(box.split("=")[1])));
    }

    /** A listed share bought on 1 June and sold on NSE on 1 November 2025, STT paid both sides, no charges entered. */
    private static CapitalGainsInput.Bucket listedSharesSold() {
        CapitalGainsInput.BucketFacts facts = new CapitalGainsInput.BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(),
                LocalDate.of(2025, 6, 1), LocalDate.of(2025, 11, 1), CapitalGainsInput.SideVenue.UNRECORDED,
                new CapitalGainsInput.SideVenue(Optional.of("NSE"), Optional.empty()), Map.of(), Optional.empty(), Optional.empty(),
                CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        return new CapitalGainsInput.Bucket(Money.of("300000"), Money.of("240000"), List.of(), facts, Optional.empty(),
                Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static ItrFormChoice.Cell at(ItrFormChoice choice, String path) {
        List<ItrFormChoice.Cell> found = choice.cells().stream().filter(cell -> cell.path().equals(path)).toList();
        assertThat(found).as(path).hasSize(1);
        return found.getFirst();
    }

    private static ItrFormChoice choose(String soldFor, String broughtIn, LocalDate furnishedOn) {
        return choose(inputs(soldFor, broughtIn, furnishedOn, Money.ZERO, List.of()), furnishedOn.isAfter(DUE) ? "S139_4" : "S139_1");
    }

    private static ItrFormChoice choose(EngineInputs inputs, String returnKind) {
        return CALCULATOR.chooseForm(inputs, new ReturnKind(returnKind));
    }

    private static EngineInputs inputs(String soldFor, String broughtIn, LocalDate furnishedOn, Money taxAtSource,
            List<CapitalGainsInput.Bucket> sales) {
        EngineInputs plain = Fixtures.salaried("2075000", "0", List.of(), Optional.empty());
        IntradayTrade trade = new IntradayTrade("RELIANCE", LocalDate.of(2025, 8, 4), Money.of(soldFor), Money.of("1000000"),
                List.of(new Charge(ChargeSide.TRANSFER, "BROKERAGE", Money.of("1000"))));
        CapitalGainsInput gains = new CapitalGainsInput(sales, Instant.parse("2026-04-15T10:00:00Z"), "run-1", Map.of(),
                List.of(), List.of(trade));
        LedgerSnapshot none = LedgerSnapshot.empty();
        LedgerSnapshot ledgers = new LedgerSnapshot(none.leaveTravelByBlock(), none.deductionAllowedIn(),
                none.retirementAllowedBefore(), none.housePropertyLossCarriedForward(), none.educationLoanInterestFirstYear(),
                none.capitalLossCarriedForward(),
                Map.of(TaxYearId.of(2024), new CarriedSpeculationLoss(Money.of(broughtIn), Money.ZERO, true)), Map.of(), Map.of());
        Map<DeclarationCode, Declaration> answers = new HashMap<>();
        LAW.declarations(YEAR).forEach(question -> answers.put(new DeclarationCode(question.code()),
                "AMOUNT".equals(question.answerKind()) ? new Declaration.Amount(Money.ZERO) : new Declaration.YesNo(false)));
        return new EngineInputs(YEAR, new RegimeCode("NEW_TAX_REGIME"), TemporalContext.forTaxYear(YEAR, LocalDate.of(2026, 12, 23)),
                plain.entered(), plain.assessee(), plain.family(), ledgers, plain.elections(), gains,
                new FilingFacts(DUE, Optional.of(furnishedOn), List.of(), taxAtSource, List.of(), answers, Optional.empty(),
                        Optional.empty()));
    }

    @ParameterizedTest
    @CsvSource({"FIRST_SCHEDULE_RATES,58500,1500", "NEW_TAX_REGIME,60000,0"})
    void chooseForm_whenChildInterestAccompaniesTrades_showsTaxableAndExemptParts(String regime, String taxable, String exempt) {
        // Given
        EngineInputs paid = inputs("1050000", "0", DUE, Money.ZERO, List.of());
        FamilySnapshot.Member child = new FamilySnapshot.Member("child", FamilySnapshot.Relationship.CHILD,
                LocalDate.of(2015, 3, 1), true, Optional.empty(), Optional.empty(), false, true);
        OtherSourceItem item = new OtherSourceItem(OtherSourceKind.OTHER_INTEREST, Money.of("60000"), Money.ZERO,
                Money.ZERO, Money.ZERO, false, Optional.empty(), Money.ZERO);
        IncomeOfAnother interest = new IncomeOfAnother(IncomeOfAnother.Relation.MINOR_CHILD, Optional.empty(), Optional.of("child"), item);
        EngineInputs parent = new EngineInputs(YEAR, new RegimeCode(regime), paid.temporal(),
                paid.entered().withIncomeOfOthers(List.of(interest)), paid.assessee(), new FamilySnapshot(List.of(child)),
                paid.ledgers(), paid.elections(), paid.capitalGains(), paid.filing());

        // When
        ItrFormChoice choice = choose(parent, "S139_1");

        // Then — only the old regime leaves 1,500 of 60,000 exempt
        assertThat(choice.form()).contains("ITR-3");
        assertThat(at(choice, "SPI[1].amount").amount()).contains(Money.of(taxable));
        assertThat(at(choice, "EI.3").amount()).contains(Money.of(exempt));
    }
}
