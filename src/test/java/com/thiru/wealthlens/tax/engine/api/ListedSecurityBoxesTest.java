package com.thiru.wealthlens.tax.engine.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.SideVenue;
import com.thiru.wealthlens.tax.engine.input.Declaration;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.FilingFacts;
import com.thiru.wealthlens.tax.engine.input.IntradayTrade;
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
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Schedule CG's two sections for a long-term gain charged under s.112(1), TY 2025-26: listed securities other than units, and
 * everything else (W-632; Gazette 2026/271436 pp.45 – 47, 102 – 103). Every figure is worked by hand in
 * {@code docs/taxplanning-build/plans/W-632.md (tag docs-history-m6)}: a salary of 20,00,000 after the standard deduction, each asset sold on
 * 1 November 2025.
 */
class ListedSecurityBoxesTest {

    private static final TaxYearId YEAR = TaxYearId.of(2025);
    private static final LocalDate SOLD = LocalDate.of(2025, 11, 1);
    private static final LocalDate DUE = LocalDate.of(2026, 8, 31);
    private static final TaxLaw LAW = new TaxLaw(ShippedRulePacks.compile("rulepacks", Set.of(YEAR)));
    private static final TaxCalculator CALCULATOR = new TaxCalculator(LAW);

    @ParameterizedTest(name = "{0}: {1} sold")
    @CsvSource({
        // the bond's 2,60,000 − 2,00,000 = 60,000 in the listed section, the fund's 1,30,000 − 1,00,000 = 30,000 outside it;
        // 2,00,000 + 12.5 % of 90,000 = 2,11,250; cess 8,450; together 2,19,700
        "ITR-2, BOND FUND, B2.a=260000 B2.b.i=200000 B2.b.ii=0 B2.b.iii=0 B2.b.iv=200000 B2.c=60000 B2.e=60000"
                + " B8.a.iii=130000 B8.b.i=100000 B8.b.ii=0 B8.b.iii=0 B8.b.iv=100000 B8.c=30000 B8.e=30000 B12=90000 C1=90000,"
                + " 2a=200000 2b=11250 6=8450 7=219700",
        "ITR-3, BOND FUND, B3.a=260000 B3.b.i=200000 B3.b.ii=0 B3.b.iii=0 B3.b.iv=200000 B3.c=60000 B3.e=60000"
                + " B9.a.iii=130000 B9.b.i=100000 B9.b.ii=0 B9.b.iii=0 B9.b.iv=100000 B9.c=30000 B9.e=30000 B13=90000 C1=90000,"
                + " 2a=200000 2b=11250 2h=8450 2i=219700",
        // a share sold on NSE with no STT paid, 3,00,000 − 2,40,000 = 60,000: 12.5 % is 7,500
        "ITR-2, SHARE, B2.a=300000 B2.b.i=240000 B2.e=60000 B3.c=0 B8.a.iii=0 B8.e=0 B12=60000, 2b=7500",
        // a gold bond sold on NSE, 80,000 − 50,000 = 30,000 (C1a): 12.5 % is 3,750
        "ITR-2, GOLD_BOND, B2.a=80000 B2.b.i=50000 B2.e=30000 B8.a.iii=0 B8.e=0 B12=30000, 2b=3750",
        // a silver fund's unit sold on NSE, 1,30,000 − 1,00,000 = 30,000: listed, but a unit, so outside it (W-638): 12.5 % is 3,750
        "ITR-2, SILVER_FUND, B2.a=0 B2.e=0 B8.a.iii=130000 B8.b.i=100000 B8.c=30000 B8.e=30000 B12=30000, 2b=3750",
        // a plot, 50,00,000 − 20,00,000 − 10,00,000 of improvement = 20,00,000, is in neither (W-634): 12.5 % is 2,50,000
        "ITR-2, PLOT, B1.g=2000000 B2.a=0 B2.e=0 B8.a.iii=0 B8.b.i=0 B8.b.ii=0 B8.b.iv=0 B8.e=0 B12=2000000, 2b=250000"})
    void chooseForm_whenALongTermGainIsChargedUnderSection112_putsItInItsOwnSection(String form, String sold, String gains, String tax) {
        // When
        ItrFormChoice choice = CALCULATOR.chooseForm(inputs(Stream.of(sold.split(" ")).map(ListedSecurityBoxesTest::sale).toList(),
                "ITR-3".equals(form)), new ReturnKind("S139_1"));

        // Then
        assertThat(choice.form()).contains(form);
        assertBoxes(choice, "CG.", gains);
        assertBoxes(choice, "B-TTI.", tax);
    }

    /** Each box, as path=rupees under the schedule, holds its figure. */
    private static void assertBoxes(ItrFormChoice choice, String schedule, String boxes) {
        assertThat(boxes.split(" ")).allSatisfy(box -> assertThat(choice.cells())
                .filteredOn(cell -> cell.path().equals(schedule + box.split("=")[0])).singleElement()
                .satisfies(cell -> assertThat(cell.amount()).contains(Money.of(box.split("=")[1]))));
    }

    private static CapitalGainsInput.Bucket sale(String asset) {
        return switch (asset) {
            case "BOND" -> bucket("BOND", LocalDate.of(2023, 6, 1), "260000", "200000",
                    Map.of("capitalgains.bond.listed", 1L, "capitalgains.bond.marketlinked", 0L), List.of());
            case "FUND" -> bucket("MUTUAL_FUND", LocalDate.of(2022, 6, 1), "130000", "100000",
                    Map.of("capitalgains.fund.equity.listed", 0L, "capitalgains.fund.debt", 10000L, "capitalgains.fund.etf.units", 0L,
                            "capitalgains.fund.etf.equity.listed", 0L, "capitalgains.fund.debtfund.units", 0L), List.of());
            case "SILVER_FUND" -> bucket("MUTUAL_FUND", new SideVenue(Optional.of("NSE"), Optional.empty()), LocalDate.of(2024, 6, 1),
                    "130000", "100000", Map.of("capitalgains.fund.equity.listed", 0L, "capitalgains.fund.debt", 0L,
                            "capitalgains.fund.etf.units", 0L, "capitalgains.fund.etf.equity.listed", 0L, "capitalgains.fund.debtfund.units", 0L),
                    List.of());
            case "SHARE" -> bucket("EQUITY", LocalDate.of(2023, 6, 1), "300000", "240000", Map.of(), List.of());
            case "GOLD_BOND" -> bucket("GOLD_BOND", LocalDate.of(2023, 6, 1), "80000", "50000", Map.of(), List.of());
            case "PLOT" -> bucket("LAND_OR_BUILDING", LocalDate.of(2022, 6, 1), "5000000", "2000000",
                    Map.of("capitalgains.property.residential", 0L),
                    List.of(new CapitalGainsInput.Improvement(LocalDate.of(2023, 6, 1), Money.of("1000000"))));
            default -> throw new IllegalArgumentException(asset);
        };
    }

    /** An asset sold on NSE with no STT paid on either side and no charges; land and a fund unit are sold off it, land bearing no STT. */
    private static CapitalGainsInput.Bucket bucket(String asset, LocalDate acquired, String consideration, String cost,
            Map<String, Long> counts, List<CapitalGainsInput.Improvement> improvements) {
        SideVenue soldOn = Set.of("LAND_OR_BUILDING", "MUTUAL_FUND").contains(asset)
                ? SideVenue.UNRECORDED : new SideVenue(Optional.of("NSE"), Optional.empty());
        return bucket(asset, soldOn, acquired, consideration, cost, counts, improvements);
    }

    private static CapitalGainsInput.Bucket bucket(String asset, SideVenue soldOn, LocalDate acquired, String consideration, String cost,
            Map<String, Long> counts, List<CapitalGainsInput.Improvement> improvements) {
        String stt = "LAND_OR_BUILDING".equals(asset) ? "NOT_APPLICABLE" : "NOT_PAID";
        BucketFacts facts = new BucketFacts(asset, stt, stt, "PURCHASE", Optional.empty(), acquired, SOLD, SideVenue.UNRECORDED,
                soldOn, counts, Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        return new CapitalGainsInput.Bucket(Money.of(consideration), Money.of(cost), List.of(), facts, Optional.empty(),
                Optional.empty(), improvements, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    /** The year's return, its questions answered no or nil; {@code intraday} adds a trade netting to nil, which asks for ITR-3. */
    private static EngineInputs inputs(List<CapitalGainsInput.Bucket> sales, boolean intraday) {
        EngineInputs plain = Fixtures.salaried("2075000", "0", List.of(), Optional.empty());
        List<IntradayTrade> trades = intraday
                ? List.of(new IntradayTrade("RELIANCE", LocalDate.of(2025, 8, 4), Money.of("1000000"), Money.of("1000000"), List.of()))
                : List.of();
        CapitalGainsInput gains = new CapitalGainsInput(sales, Instant.parse("2026-04-15T10:00:00Z"), "run-1", Map.of(), List.of(), trades);
        Map<DeclarationCode, Declaration> answers = new HashMap<>();
        LAW.declarations(YEAR).forEach(question -> answers.put(new DeclarationCode(question.code()),
                "AMOUNT".equals(question.answerKind()) ? new Declaration.Amount(Money.ZERO) : new Declaration.YesNo(false)));
        return new EngineInputs(YEAR, new RegimeCode("NEW_TAX_REGIME"), TemporalContext.forTaxYear(YEAR, LocalDate.of(2026, 12, 23)),
                plain.entered(), plain.assessee(), plain.family(), plain.ledgers(), plain.elections(), gains,
                new FilingFacts(DUE, Optional.of(DUE), List.of(), Money.ZERO, List.of(), answers, Optional.empty(), Optional.empty()));
    }
}
