package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.input.Assessee;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Agreement;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Improvement;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.SideVenue;
import com.thiru.wealthlens.tax.engine.input.Declaration;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.HouseReinvestment;
import com.thiru.wealthlens.tax.engine.input.Individual;
import com.thiru.wealthlens.tax.engine.input.IntradayTrade;
import com.thiru.wealthlens.tax.engine.rules.condition.ResidentialStatus;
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

/**
 * Schedule CG's property section, one entry for each sale, TY 2025-26 (W-634; Gazette 2026/271436 pp.43 – 45, 98 – 102). Every
 * figure is worked by hand in {@code docs/taxplanning-build/plans/W-634.md (tag docs-history-m6)} and, for the indexed lines, {@code W-635.md}: a salary of 20,00,000 after the standard
 * deduction, everything sold on 1 November 2025.
 */
class PropertySaleBoxesTest {

    private static final TaxYearId YEAR = TaxYearId.of(2025);
    private static final LocalDate SOLD = LocalDate.of(2025, 11, 1);
    private static final LocalDate DUE = LocalDate.of(2026, 8, 31);
    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(YEAR)));
    private static final TaxCalculator CALCULATOR = new TaxCalculator(LAW);

    /** Bought for 20,00,000, improved for 10,00,000, sold for 50,00,000 against a stamp duty value of 56,00,000. */
    private static final CapitalGainsInput.Bucket PLOT = plot(LocalDate.of(2022, 6, 1), "5000000", "2000000",
            Optional.of("5600000"), Optional.empty(), List.of(new Improvement(LocalDate.of(2023, 6, 1), Money.of("1000000"))));

    @Test
    void chooseForm_whenAPlotAndAFundAreSold_putsThePlotInItsOwnSection() {
        // When
        ItrFormChoice choice = choose(false, List.of(), PLOT, fund());

        // Then — 1.10 × 50,00,000 = 55,00,000 < 56,00,000, so 56,00,000 − 30,00,000 = 26,00,000; the fund's 30,000 is alone in B8;
        // 2,00,000 + 12.5 % of 26,30,000 = 5,28,750; cess 21,150; together 5,49,900
        assertThat(choice.form()).contains("ITR-2");
        assertBoxes(choice, "CG.B1[1].a.i=5000000 CG.B1[1].a.ii=5600000 CG.B1[1].a.iii=5600000 CG.B1[1].b.i=2000000"
                + " CG.B1[1].b.iib.a=1000000 CG.B1[1].b.iii=0 CG.B1[1].b.iv=3000000 CG.B1[1].c=2600000 CG.B1[1].d=0"
                + " CG.B1[1].e=2600000 CG.B1.g=2600000 CG.A1.total=0 CG.B8.a.iii=130000 CG.B8.b.ii=0 CG.B8.e=30000"
                + " CG.B12=2630000 CG.C1=2630000 B-TI.3e=2630000 B-TTI.2b=328750 B-TTI.6=21150 B-TTI.7=549900");
        assertThat(List.of("dates", "f", "b.iib.b", "e.ii.note")).allSatisfy(field -> assertThat(at(choice, "CG.B1[1]." + field)
                .unavailableBecause()).isPresent());
    }

    @Test
    void chooseForm_whenTheCapLimitsTheTax_showsItsWorkingOnBothForms() {
        // Given — bought on 1 June 2005 for 10,00,000, sold for 36,00,000: the index is 117, then 376
        CapitalGainsInput.Bucket old = plot(LocalDate.of(2005, 6, 1), "3600000", "1000000", Optional.of("3600000"), Optional.empty(), List.of());

        // When
        ItrFormChoice onItr2 = choose(false, List.of(), old);
        ItrFormChoice onItr3 = choose(true, List.of(), old);

        // Then — 10,00,000 × 376/117 = 32,13,675.21; 36,00,000 less that is 3,86,324.79, at 20 % 77,264.96; 12.5 % of 26,00,000 is
        // 3,25,000, and 3,25,000 − 77,264.96 = 2,47,735.04 is ignored, which leaves the tax charged at special rates
        assertThat(onItr2.form()).contains("ITR-2");
        assertThat(onItr3.form()).contains("ITR-3");
        assertThat(List.of(onItr2, onItr3)).allSatisfy(choice -> assertBoxes(choice, "CG.B1[1].e=2600000 CG.B1[1].b.iia=3213675.21"
                + " CG.B1[1].b.iib.c=0 CG.B1[1].b.iva=3213675.21 CG.B1[1].ca=386324.79 CG.B1[1].ea=386324.79 CG.B1[1].e.i.A=325000"
                + " CG.B1[1].e.i.B=77264.96 CG.B1[1].e.ii=247735.04 CG.B1.h=247735.04 B-TTI.2b=77264.96"));
    }

    @Test
    void chooseForm_whenTheCapDoesNotLimitTheTax_showsNoExcess() {
        // When
        ItrFormChoice choice = choose(false, List.of(), PLOT);

        // Then — 20,00,000 × 376/331 = 22,71,903.32 and 10,00,000 × 376/348 = 10,80,459.77; 56,00,000 less both is 22,47,636.91,
        // at 20 % 4,49,527.38, above 12.5 % of 26,00,000
        assertBoxes(choice, "CG.B1[1].b.iia=2271903.32 CG.B1[1].b.iib.c=1080459.77 CG.B1[1].b.iva=3352363.09 CG.B1[1].ca=2247636.91"
                + " CG.B1[1].ea=2247636.91 CG.B1[1].e.i.A=325000 CG.B1[1].e.i.B=449527.38 CG.B1[1].e.ii=0 CG.B1.h=0");
    }

    @Test
    void chooseForm_whenTheCapLimitsTwoSales_addsTheirExcess() {
        // Given
        CapitalGainsInput.Bucket first = plot(LocalDate.of(2005, 6, 1), "3600000", "1000000", Optional.of("3600000"), Optional.empty(), List.of());
        CapitalGainsInput.Bucket second = plot(LocalDate.of(2005, 6, 1), "1800000", "500000", Optional.of("1800000"), Optional.empty(), List.of());

        // When
        ItrFormChoice choice = choose(false, List.of(), first, second);

        // Then — the second: 5,00,000 × 376/117 = 16,06,837.61; 1,93,162.39 at 20 % is 38,632.48; 1,62,500 − 38,632.48 = 1,23,867.52
        assertBoxes(choice, "CG.B1[1].e.ii=247735.04 CG.B1[2].e.ii=123867.52 CG.B1.h=371602.56");
    }

    @Test
    void chooseForm_whenACappedGainIsPartlyPutIntoANewHouse_takesTheWholeDeductionAsTheFormStates() {
        // Given — 10,00,000 of 40,00,000 put into a house
        CapitalGainsInput.Bucket old = plot(LocalDate.of(2005, 6, 1), "4000000", "1000000", Optional.of("4000000"), Optional.empty(), List.of());

        // When
        ItrFormChoice choice = choose(false, List.of(house("1000000")), old);

        // Then — the form: 7,86,324.79 − 7,50,000 = 36,324.79, at 20 % 7,264.96; 2,81,250 − 7,264.96 = 2,73,985.04. The tax charged
        // takes the exemption in proportion (D-1208): 7,86,324.79 × 30/40 = 5,89,743.59, at 20 % 1,17,948.72
        assertBoxes(choice, "CG.B1[1].d=750000 CG.B1[1].e=2250000 CG.B1[1].ca=786324.79 CG.B1[1].ea=36324.79 CG.B1[1].e.i.A=281250"
                + " CG.B1[1].e.i.B=7264.96 CG.B1[1].e.ii=273985.04 CG.B1.h=273985.04 B-TTI.2b=117948.72");
        assertThat(at(choice, "CG.B1[1].e.ii.note").unavailableBecause().orElseThrow()).contains("new house");
    }

    @Test
    void chooseForm_whenANonResidentSells_saysTheCapDoesNotReachTheSale() {
        // Given
        CapitalGainsInput.Bucket old = plot(LocalDate.of(2005, 6, 1), "3600000", "1000000", Optional.of("3600000"), Optional.empty(), List.of());
        Individual person = new Individual(LocalDate.of(1985, 6, 1), ResidentialStatus.NON_RESIDENT, Optional.empty(), Optional.empty());

        // When
        ItrFormChoice choice = choose(person, false, List.of(), old);

        // Then
        assertBoxes(choice, "CG.B1[1].e=2600000 CG.B1[1].e.ii=0 CG.B1.h=0 B-TTI.2b=325000");
        assertThat(at(choice, "CG.B1[1].b.iia").unavailableBecause()).contains("The cap on the tax does not reach this sale: it is"
                + " for land or a building a resident acquired before 23 July 2024");
    }

    @Test
    void chooseForm_whenThereAreAlsoIntradayTrades_fillsTheSameSectionOnItr3() {
        // When
        ItrFormChoice choice = choose(true, List.of(), PLOT, fund());

        // Then
        assertThat(choice.form()).contains("ITR-3");
        assertBoxes(choice, "CG.B1[1].a.iii=5600000 CG.B1[1].b.iv=3000000 CG.B1[1].e=2600000 CG.B1.g=2600000 CG.B9.a.iii=130000"
                + " CG.B9.e=30000 CG.B13=2630000 B-TTI.2b=328750 B-TTI.2i=549900");
    }

    @Test
    void chooseForm_whenAPlotIsSoldWithinTwentyFourMonths_putsItInTheShortTermSection() {
        // Given
        CapitalGainsInput.Bucket plot = plot(LocalDate.of(2024, 6, 1), "1200000", "1000000", Optional.of("1200000"), Optional.empty(),
                List.of());

        // When
        ItrFormChoice choice = choose(false, List.of(), plot);

        // Then — 12,00,000 − 10,00,000 = 2,00,000
        assertBoxes(choice, "CG.A1[1].a.i=1200000 CG.A1[1].a.ii=1200000 CG.A1[1].a.iii=1200000 CG.A1[1].b.i=1000000"
                + " CG.A1[1].b.ii=0 CG.A1[1].b.iv=1000000 CG.A1[1].c=200000 CG.A1[1].e=200000 CG.A1.total=200000 CG.A5.a.iii=0"
                + " CG.A5.b.i=0 CG.A5.e=0 CG.A9=200000 CG.B1.g=0 CG.B12=0 B-TI.3e=200000");
        assertThat(at(choice, "CG.A1[1].d").unavailableBecause()).isPresent();
    }

    @Test
    void chooseForm_whenTwoPropertiesAreSold_givesEachItsOwnEntryAndOneTotal() {
        // Given — the second sold for 30,00,000, cost 25,00,000, stored before its stamp duty value was asked for
        CapitalGainsInput.Bucket second = plot(LocalDate.of(2021, 6, 1), "3000000", "2500000", Optional.empty(), Optional.empty(), List.of());

        // When
        ItrFormChoice choice = choose(false, List.of(), PLOT, second);

        // Then — 26,00,000 + 5,00,000 = 31,00,000
        assertBoxes(choice, "CG.B1[1].e=2600000 CG.B1[2].a.i=3000000 CG.B1[2].a.iii=3000000 CG.B1[2].e=500000 CG.B1.g=3100000"
                + " CG.B8.e=0 CG.B12=3100000");
        assertThat(at(choice, "CG.B1[2].a.ii").amount()).isEmpty();
    }

    @Test
    void chooseForm_whenAnEarlierAgreementsValueIsTaken_showsThatValue() {
        // Given — agreed on 1 March 2025 at a stamp duty value of 52,00,000, part paid by UPI that day; 56,00,000 at registration
        Agreement agreement = new Agreement(LocalDate.of(2025, 3, 1), Money.of("5200000"),
                List.of(new CapitalGainsInput.Payment(LocalDate.of(2025, 3, 1), Money.of("100000"), "UPI")));
        CapitalGainsInput.Bucket plot = plot(LocalDate.of(2022, 6, 1), "5000000", "2000000", Optional.of("5600000"),
                Optional.of(agreement), List.of());

        // When
        ItrFormChoice choice = choose(false, List.of(), plot);

        // Then — 52,00,000 does not exceed 55,00,000, so the price stands: 50,00,000 − 20,00,000 = 30,00,000
        assertBoxes(choice, "CG.B1[1].a.i=5000000 CG.B1[1].a.ii=5200000 CG.B1[1].a.iii=5000000 CG.B1[1].e=3000000");
    }

    @Test
    void chooseForm_whenTheGainIsPutIntoANewHouse_showsTheGainAfterTheExemption() {
        // Given — 30,00,000 of 60,00,000 put into a house bought a month later
        CapitalGainsInput.Bucket plot = plot(LocalDate.of(2022, 6, 1), "6000000", "2000000", Optional.of("6000000"), Optional.empty(),
                List.of());

        // When
        ItrFormChoice choice = choose(false, List.of(house("3000000")), plot);

        // Then — s.54F: 40,00,000 × 30/60 = 20,00,000 exempt
        assertBoxes(choice, "CG.B1[1].c=4000000 CG.B1[1].d=2000000 CG.B1[1].e=2000000 CG.B1.g=2000000 CG.B12=2000000 CG.C1=2000000"
                + " B-TI.3e=2000000");
    }

    @Test
    void chooseForm_whenAGainOnSharesIsPutIntoANewHouse_showsTheDeductionInTheirSection() {
        // Given — shares sold on NSE for 10,00,000, cost 6,00,000, STT paid; 5,00,000 of it put into a house
        CapitalGainsInput.Bucket shares = bucket(new Asset("EQUITY", "PAID", new SideVenue(Optional.of("NSE"), Optional.empty()), Map.of()),
                LocalDate.of(2023, 6, 1), "1000000", "600000", new Extras(Optional.empty(), Optional.empty(), List.of()));

        // When
        ItrFormChoice choice = choose(false, List.of(house("500000")), shares);

        // Then — 4,00,000 × 5/10 = 2,00,000 exempt
        assertBoxes(choice, "CG.B3.a=400000 CG.B3.b=200000 CG.B3.c=200000 CG.B2.d=0 CG.B12=200000 CG.C1=200000 B-TI.3e=200000");
    }

    /** What a sale's asset is, and how it was sold. */
    private record Asset(String kind, String stt, SideVenue soldOn, Map<String, Long> counts) {
    }

    /** What only a property sale carries. */
    private record Extras(Optional<Money> stampDutyValue, Optional<Agreement> agreement, List<Improvement> improvements) {
    }

    private static CapitalGainsInput.Bucket plot(LocalDate acquired, String price, String cost, Optional<String> stampDutyValue,
            Optional<Agreement> agreement, List<Improvement> improvements) {
        return bucket(new Asset("LAND_OR_BUILDING", "NOT_APPLICABLE", SideVenue.UNRECORDED, Map.of("capitalgains.property.residential", 0L)),
                acquired, price, cost, new Extras(stampDutyValue.map(Money::of), agreement, improvements));
    }

    /** A debt fund's units: 1,30,000 − 1,00,000 = 30,000, long-term. */
    private static CapitalGainsInput.Bucket fund() {
        Map<String, Long> shares = Map.of("capitalgains.fund.equity.listed", 0L, "capitalgains.fund.debt", 10000L,
                "capitalgains.fund.etf.units", 0L, "capitalgains.fund.etf.equity.listed", 0L, "capitalgains.fund.debtfund.units", 0L);
        return bucket(new Asset("MUTUAL_FUND", "NOT_PAID", SideVenue.UNRECORDED, shares), LocalDate.of(2022, 6, 1), "130000", "100000",
                new Extras(Optional.empty(), Optional.empty(), List.of()));
    }

    private static CapitalGainsInput.Bucket bucket(Asset asset, LocalDate acquired, String price, String cost, Extras extras) {
        BucketFacts facts = new BucketFacts(asset.kind(), asset.stt(), asset.stt(), "PURCHASE", Optional.empty(), acquired, SOLD,
                SideVenue.UNRECORDED, asset.soldOn(), asset.counts(), Optional.empty(), Optional.empty(),
                CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        return new CapitalGainsInput.Bucket(Money.of(price), Money.of(cost), List.of(), facts, extras.stampDutyValue(), extras.agreement(),
                extras.improvements(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static HouseReinvestment house(String cost) {
        return new HouseReinvestment(SOLD, Optional.of(SOLD.plusMonths(1)), false, Money.of(cost), 0, 0, List.of());
    }

    /** Each box, as path=rupees, holds its figure. */
    private static void assertBoxes(ItrFormChoice choice, String boxes) {
        assertThat(boxes.split(" ")).allSatisfy(box -> assertThat(at(choice, box.split("=")[0]).amount())
                .contains(Money.of(box.split("=")[1])));
    }

    private static ItrFormChoice.Cell at(ItrFormChoice choice, String path) {
        List<ItrFormChoice.Cell> found = choice.cells().stream().filter(cell -> cell.path().equals(path)).toList();
        assertThat(found).as(path).hasSize(1);
        return found.getFirst();
    }

    /** The year's return, its questions answered no or nil; {@code intraday} adds a trade netting to nil, which asks for ITR-3. */
    private static ItrFormChoice choose(boolean intraday, List<HouseReinvestment> houses, CapitalGainsInput.Bucket... sales) {
        return choose(Fixtures.salaried("2075000", "0", List.of(), Optional.empty()).assessee(), intraday, houses, sales);
    }

    private static ItrFormChoice choose(Assessee person, boolean intraday, List<HouseReinvestment> houses, CapitalGainsInput.Bucket... sales) {
        EngineInputs plain = Fixtures.salaried("2075000", "0", List.of(), Optional.empty());
        List<IntradayTrade> trades = intraday
                ? List.of(new IntradayTrade("RELIANCE", LocalDate.of(2025, 8, 4), Money.of("1000000"), Money.of("1000000"), List.of()))
                : List.of();
        CapitalGainsInput gains = new CapitalGainsInput(List.of(sales), Instant.parse("2026-04-15T10:00:00Z"), "run-1", Map.of(),
                List.of(), trades);
        Map<DeclarationCode, Declaration> answers = new HashMap<>();
        LAW.declarations(YEAR).forEach(question -> answers.put(new DeclarationCode(question.code()),
                "AMOUNT".equals(question.answerKind()) ? new Declaration.Amount(Money.ZERO) : new Declaration.YesNo(false)));
        return CALCULATOR.chooseForm(new EngineInputs(YEAR, new RegimeCode("NEW_TAX_REGIME"),
                TemporalContext.forTaxYear(YEAR, LocalDate.of(2026, 12, 23)), plain.entered().withHouseReinvestments(houses),
                person, plain.family(), plain.ledgers(), plain.elections(), gains,
                new FilingFacts(DUE, Optional.of(DUE), List.of(), Money.ZERO, List.of(), answers, Optional.empty(), Optional.empty())),
                new ReturnKind("S139_1"));
    }
}
