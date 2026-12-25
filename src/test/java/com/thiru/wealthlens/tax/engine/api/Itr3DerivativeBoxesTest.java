package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;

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

/**
 * ITR-3's boxes for futures and options, TY 2025-26 (W-622b; Gazette 2026/271436 pp.83 – 130). Every figure is worked by hand in
 * the second half of {@code docs/taxplanning-build/plans/W-622.md}: a salary of 20,00,000 after the 75,000 standard deduction.
 */
class Itr3DerivativeBoxesTest {

    private static final TaxYearId YEAR = TaxYearId.of(2025);
    private static final TaxYearId EARLIER = TaxYearId.of(2024);
    private static final LocalDate DUE = LocalDate.of(2026, 8, 31);
    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(YEAR)));
    private static final TaxCalculator CALCULATOR = new TaxCalculator(LAW);

    @ParameterizedTest(name = "futures and options {0}, intraday {1}, interest {2}, brought in {3} and {4}, furnished {5}")
    @CsvSource({
        // 1. a profit of 2,80,000 after charges: 20,00,000 + 2,80,000
        "280000, 0, 0, 0, 0, 2026-08-31, "
                + "BP.A.1=280000 BP.A.2a=0 BP.A.6=280000 BP.A.10=280000 BP.A.13=280000 BP.A.34=280000 BP.A.36=280000 BP.A.37=280000 "
                + "BP.B.42=0 BP.D=280000 BP.E.i=0 BP.E.ii.1=0 BP.E.ii.2=0 BP.E.ii.3=0 BP.E.iv=0 BP.E.v=0 CYLA.i.3=0 CYLA.iv.1=280000 "
                + "CYLA.iv.2=0 CYLA.iv.4=0 CYLA.iv.5=280000 CYLA.v.1=0 CYLA.v.5=0 CYLA.xvi.3=0 CYLA.xvii.3=0 BFLA.iii.1=280000 "
                + "BFLA.iii.2=0 BFLA.iii.5=280000 BFLA.xvi.5=2280000 CFL.xix.5c=0 CFL.xix.6=0 B-TI.3i=280000 B-TI.3ii=0 B-TI.3v=280000 "
                + "B-TI.6=2280000 B-TI.7=0 B-TI.8=2280000 B-TI.10=2280000 B-TI.18=0",
        // 2. 3,00,000 lost − 49,000 of intraday profit = 2,51,000; − 1,20,000 of interest = 1,31,000 carried
        "-300000, 49000, 120000, 0, 0, 2026-08-31, "
                + "BP.A.1=-251000 BP.A.2a=49000 BP.A.6=-300000 BP.A.37=-300000 BP.B.39=49000 BP.B.42=49000 BP.D=-251000 BP.E.i=300000 "
                + "BP.E.ii.1=49000 BP.E.ii.2=49000 BP.E.ii.3=0 BP.E.iv=49000 BP.E.v=251000 CYLA.i.3=251000 CYLA.iv.1=0 CYLA.v.1=0 "
                + "CYLA.xiii.1=120000 CYLA.xiii.3=120000 CYLA.xiii.5=0 CYLA.ii.5=2000000 CYLA.xvi.3=120000 CYLA.xvii.3=131000 "
                + "BFLA.iii.1=0 BFLA.iv.1=0 BFLA.xvi.5=2000000 CFL.xix.5c=131000 CFL.xix.6=0 B-TI.3i=0 B-TI.3ii=0 B-TI.3v=0 "
                + "B-TI.6=2120000 B-TI.7=120000 B-TI.8=2000000 B-TI.10=2000000 B-TI.18=131000",
        // 5. the same on a late return: nothing is carried (1961 s.80)
        "-300000, 49000, 120000, 0, 0, 2026-09-15, "
                + "CYLA.xvii.3=131000 CFL.xix.5c=0 B-TI.7=120000 B-TI.10=2000000 B-TI.18=0",
        // 3. 2,80,000 − 1,31,000 brought in = 1,49,000
        "280000, 0, 0, 0, 131000, 2026-08-31, "
                + "BP.A.37=280000 CYLA.iv.5=280000 BFLA.iii.1=280000 BFLA.iii.2=131000 BFLA.iii.5=149000 BFLA.iv.2=0 BFLA.xv.2=131000 "
                + "BFLA.xvi.5=2149000 CFL.xix.5c=0 B-TI.3i=280000 B-TI.6=2280000 B-TI.7=0 B-TI.9=131000 B-TI.10=2149000",
        // 4. an intraday loss of 40,000 stays apart: A1 = D = 2,80,000 − 40,000, as the form adds them
        "280000, -40000, 0, 0, 0, 2026-08-31, "
                + "BP.A.1=240000 BP.A.2a=-40000 BP.A.37=280000 BP.B.42=-40000 BP.D=240000 BP.E.i=0 BP.E.ii.1=0 BP.E.iv=0 BP.E.v=0 "
                + "CYLA.iv.5=280000 CYLA.v.5=0 CFL.xix.5c=0 CFL.xix.6=40000 B-TI.3i=280000 B-TI.3ii=0 B-TI.6=2280000 B-TI.7=0 "
                + "B-TI.10=2280000 B-TI.18=40000",
        // 6. 49,000 − 40,000 = 9,000; 3,00,000 takes 2,80,000 and then those 9,000
        "280000, 49000, 0, 40000, 300000, 2026-08-31, "
                + "BFLA.iii.1=280000 BFLA.iii.2=280000 BFLA.iii.5=0 BFLA.iv.1=49000 BFLA.iv.2=49000 BFLA.iv.5=0 BFLA.xv.2=329000 "
                + "BFLA.xvi.5=2000000 B-TI.3v=329000 B-TI.6=2329000 B-TI.9=329000 B-TI.10=2000000"})
    void chooseForm_whenThereAreFuturesAndOptions_fillsTheirBoxes(String derivatives, String intraday, String interest,
            String intradayLoss, String businessLoss, LocalDate furnishedOn, String boxes) {
        // When
        ItrFormChoice choice = choose(inputs(derivatives, intraday, interest, List.of(), ledgers(intradayLoss, businessLoss),
                furnishedOn), furnishedOn);

        // Then
        assertBoxes(choice, boxes);
    }

    @Test
    void chooseForm_whenALossMeetsAShortTermGain_showsItInColumnThree() {
        // Given — a loss of 1,00,000 beside a gain of 60,000 on listed shares held five months
        EngineInputs inputs = inputs("-100000", "0", "0", List.of(listedSharesSold()), ledgers("0", "0"), DUE);

        // When / Then — 1,00,000 − 60,000 = 40,000 carried
        assertBoxes(choose(inputs, DUE), "CYLA.vii.1=60000 CYLA.vii.3=60000 CYLA.vii.5=0 CYLA.xi.3=0 CYLA.iii.3=0 CYLA.xvi.3=60000"
                + " CYLA.xvii.3=40000 CFL.xix.5c=40000 B-TI.6=2060000 B-TI.7=60000 B-TI.10=2000000");
    }

    @Test
    void chooseForm_whenTheFormDoesNotSayHow_leavesTheAccountsToThePersonWithANote() {
        // When
        ItrFormChoice choice = choose(inputs("280000", "0", "0", List.of(), ledgers("0", "0"), DUE), DUE);

        // Then — turnover is not defined, and the result goes in one of two places, by whether books are kept
        assertThat(List.of("TA.12c", "PL.64.i.a")).allSatisfy(path -> {
            assertThat(at(choice, path).amount()).isEmpty();
            assertThat(at(choice, path).unavailableBecause().orElseThrow()).contains("turnover of futures and options");
        });
        assertThat(List.of("TA.12d", "PL.64.i.b-d")).allSatisfy(path -> {
            assertThat(at(choice, path).amount()).isEmpty();
            assertThat(at(choice, path).unavailableBecause().orElseThrow()).contains("item 36").contains("one place only");
        });
    }

    /** Each box, as path=rupees, holds its figure. */
    private static void assertBoxes(ItrFormChoice choice, String boxes) {
        assertThat(choice.form()).contains("ITR-3");
        assertThat(boxes.split(" ")).allSatisfy(box -> assertThat(at(choice, box.split("=")[0]).amount()).as(box)
                .contains(Money.of(box.split("=")[1])));
    }

    private static ItrFormChoice.Cell at(ItrFormChoice choice, String path) {
        List<ItrFormChoice.Cell> found = choice.cells().stream().filter(cell -> cell.path().equals(path)).toList();
        assertThat(found).as(path).hasSize(1);
        return found.getFirst();
    }

    private static ItrFormChoice choose(EngineInputs inputs, LocalDate furnishedOn) {
        return CALCULATOR.chooseForm(inputs, new ReturnKind(furnishedOn.isAfter(DUE) ? "S139_4" : "S139_1"));
    }

    private static LedgerSnapshot ledgers(String intradayLoss, String businessLoss) {
        LedgerSnapshot none = LedgerSnapshot.empty();
        return new LedgerSnapshot(none.leaveTravelByBlock(), none.deductionAllowedIn(), none.retirementAllowedBefore(),
                none.housePropertyLossCarriedForward(), none.educationLoanInterestFirstYear(), none.capitalLossCarriedForward(),
                Map.of(EARLIER, new CarriedSpeculationLoss(Money.of(intradayLoss), Money.ZERO, true)),
                Map.of(EARLIER, new CarriedBusinessLoss(Money.of(businessLoss), Money.ZERO, true)), Map.of());
    }

    /** A listed share bought on 1 June for 2,40,000 and sold on NSE on 1 November 2025 for 3,00,000, STT paid both sides. */
    private static CapitalGainsInput.Bucket listedSharesSold() {
        CapitalGainsInput.BucketFacts facts = new CapitalGainsInput.BucketFacts("EQUITY", "PAID", "PAID", "PURCHASE", Optional.empty(),
                LocalDate.of(2025, 6, 1), LocalDate.of(2025, 11, 1), CapitalGainsInput.SideVenue.UNRECORDED,
                new CapitalGainsInput.SideVenue(Optional.of("NSE"), Optional.empty()), Map.of(), Optional.empty(), Optional.empty(),
                CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        return new CapitalGainsInput.Bucket(Money.of("300000"), Money.of("240000"), List.of(), facts, Optional.empty(),
                Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    /** {@code derivatives} is the result after charges of 20,000; {@code intraday} the day trades' result, nil for no trade. */
    private static EngineInputs inputs(String derivatives, String intraday, String interest, List<CapitalGainsInput.Bucket> sales,
            LedgerSnapshot ledgers, LocalDate furnishedOn) {
        EngineInputs plain = Fixtures.salaried("2075000", "0", List.of(), Optional.empty());
        EnteredFacts entered = Fixtures.withDerivatives(plain.entered(), new DerivativeResult("ZERODHA",
                Money.of(derivatives).plus(Money.of("20000")), Map.of("BROKERAGE", Money.of("20000"))))
                .withOtherSourceItems(List.of(new OtherSourceItem(OtherSourceKind.OTHER_INTEREST, Money.of(interest), Money.ZERO,
                        Money.ZERO, Money.ZERO, false, Optional.empty(), Money.ZERO)));
        Money result = Money.of(intraday);
        List<IntradayTrade> trades = result.equals(Money.ZERO) ? List.of() : List.of(new IntradayTrade("RELIANCE",
                LocalDate.of(2025, 8, 4), Money.of("1000000").plus(result), Money.of("1000000"), List.of()));
        Map<DeclarationCode, Declaration> answers = new HashMap<>();
        LAW.declarations(YEAR).forEach(question -> answers.put(new DeclarationCode(question.code()),
                "AMOUNT".equals(question.answerKind()) ? new Declaration.Amount(Money.ZERO) : new Declaration.YesNo(false)));
        return new EngineInputs(YEAR, new RegimeCode("NEW_TAX_REGIME"), TemporalContext.forTaxYear(YEAR, LocalDate.of(2026, 12, 23)),
                entered, plain.assessee(), plain.family(), ledgers, plain.elections(),
                new CapitalGainsInput(sales, Instant.parse("2026-04-15T10:00:00Z"), "run-1", Map.of(), List.of(), trades),
                new FilingFacts(DUE, Optional.of(furnishedOn), List.of(), Money.ZERO, List.of(), answers, Optional.empty(),
                        Optional.empty()));
    }
}
