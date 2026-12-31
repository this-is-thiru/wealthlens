package com.thiru.wealthlens.tax.planning.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentValuationService;
import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleRequest;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyValuation;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.trade.service.PropertySaleService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.input.Individual;
import com.thiru.wealthlens.tax.engine.node.TaxByBasisNode;
import com.thiru.wealthlens.tax.engine.pipeline.BucketOutcome;
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.pipeline.HeadsAfterSetOff;
import com.thiru.wealthlens.tax.engine.pipeline.MoneyValue;
import com.thiru.wealthlens.tax.engine.pipeline.NodeResult;
import com.thiru.wealthlens.tax.engine.pipeline.SpecialRateId;
import com.thiru.wealthlens.tax.engine.pipeline.TaxByBasis;
import com.thiru.wealthlens.tax.engine.rules.condition.ResidentialStatus;
import com.thiru.wealthlens.tax.engine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.tax.engine.rules.generated.NodeIds;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.test.CapitalGainsHarness;
import com.thiru.wealthlens.tax.engine.test.LockedInstruments;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import com.thiru.wealthlens.tax.engine.trace.Notice;
import com.thiru.wealthlens.tax.engine.trace.TraceAnnotation;
import com.thiru.wealthlens.tax.engine.trace.TraceLine;
import com.thiru.wealthlens.testsupport.TradeHolders;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * A land sale's fair market value on 1-4-2001 from its request to the cost of acquisition, the gain, the cap's indexed
 * measure, the tax and the notices (2025 s.90(9)(a), (10); 1961 s.55(2)(b)(i) and its proviso; W-088g8): entered for the
 * base date, it replaces the price and the purchase's stamp duty and registration, capped at the stamp-duty value then.
 *
 * <p>Every figure is worked by hand in {@code docs/modules/taxplanning.md} §11 (W-088g8) and {@code plans/W-088g8.md (tag docs-history-m6)}, from
 * the shipped Cost Inflation Index: 2001-02 100, 2025-26 376, 2026-27 384. Every case is a plot bought 1-5-1998 for
 * 10,00,000 with 50,000 stamp duty and 20,000 registration, sold on 1 June for 90,00,000 at that stamp-duty value.
 */
@ExtendWith(MockitoExtension.class)
class FairMarketValueCapitalGainsTest {

    private static final String EMAIL = "user@example.com";

    private static final CapitalGainsPart LONG_TERM_OTHER = new CapitalGainsPart("LONG_TERM_OTHER");

    private static final RegimeCode FIRST_SCHEDULE_RATES = new RegimeCode("FIRST_SCHEDULE_RATES");

    private static final SpecialRateId LONG_OTHER = new SpecialRateId("RATE_CG_LONG_OTHER");

    private static final RuleId OPTION = new RuleId("CG-COST-FAIR-MARKET-VALUE");

    private static final RuleId CHARGE_COST = new RuleId("CG-CHARGE-COST");

    private static final LocalDate BASE_DATE = LocalDate.of(2001, 4, 1);

    @Mock
    private TradeOutcomeRepository tradeOutcomeRepository;

    /** The plot bought on {@code bought} for {@code cost}, sold on 1 June of {@code year}, with {@code valuation} or none. */
    private static PropertySaleRequest sale(LocalDate bought, double cost, int year, PropertyValuation valuation) {
        PropertySaleRequest request = new PropertySaleRequest();
        request.setPropertyName("Plot 9");
        request.setAcquiredOn(bought);
        request.setCostRupees(cost);
        request.setAcquisitionExpenses(Map.of("STAMP_DUTY", 50000.0, "REGISTRATION", 20000.0));
        request.setTransferredOn(LocalDate.of(year, 6, 1));
        request.setConsiderationRupees(9000000);
        request.setStampDutyValueRupees(9000000.0);
        request.setValuation(valuation);
        return request;
    }

    private static PropertySaleRequest plot1998(int year, PropertyValuation valuation) {
        return sale(LocalDate.of(1998, 5, 1), 1000000, year, valuation);
    }

    /** Case D: valued at 25,00,000 on the base date, its stamp-duty value then 20,00,000. */
    private static PropertyValuation caseD() {
        return new PropertyValuation(BASE_DATE, 2500000, 2000000.0);
    }

    private NodeResult runOf(int year, PropertySaleRequest request) {
        PropertySaleService service = new PropertySaleService(tradeOutcomeRepository, TradeHolders.ownHolderOnly(), Clock.systemUTC());
        service.recordSale(UserMail.from(EMAIL), request);
        ArgumentCaptor<TradeOutcomeEntity> saved = ArgumentCaptor.forClass(TradeOutcomeEntity.class);
        verify(tradeOutcomeRepository, times(1)).save(saved.capture());
        when(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndSellDateBetween(eq(EMAIL), any(), any(), any())).thenReturn(saved.getAllValues());
        CapitalGainsInput input = new CapitalGainsAdapter(new CapitalGainsSummaryService(tradeOutcomeRepository,
                mock(InstrumentFundSharesService.class), mock(InstrumentService.class),
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                mock(InstrumentValuationService.class), mock(SecurityMovementRepository.class), mock(TransactionRepository.class)), mock(HeldTradeService.class), mock(InstrumentService.class), mock(TaxLaw.class))
                .inputFor(EMAIL, TradeHolders.PORTFOLIO_HOLDER, TaxYearId.of(year));
        return CapitalGainsHarness.run(year, input);
    }

    private static CapitalGainsHead headOf(NodeResult result) {
        return (CapitalGainsHead) result.value();
    }

    private static Money indexedGainOf(CapitalGainsHead head) {
        return head.indexedGains().get(LONG_TERM_OTHER).getFirst().indexedGain();
    }

    /** The messages of the notices that name the fair-market-value row, or name no row at all. */
    private static List<String> valueNotices(NodeResult result) {
        return result.annotations().stream().flatMap(annotation -> annotation.notices().stream())
                .filter(notice -> notice.relatedRules().isEmpty() || notice.relatedRules().contains(OPTION))
                .map(Notice::message).toList();
    }

    @ParameterizedTest(name = "valued {0} at {1}, stamp-duty value {2}: cost {3}, gain {4}, indexed {5}, tax {6}")
    @CsvSource({
        // today: no value entered — 10,00,000 + 70,000; 90,00,000 - 10,70,000 x 376/100 (40,23,200)
        ",           ,        ,        1070000, 7930000, 4976800, 991250",
        // D: capped at 20,00,000; 90,00,000 - 20,00,000 x 376/100 (75,20,000); 20 % of 14,80,000
        "2001-04-01, 2500000, 2000000, 2000000, 7000000, 1480000, 296000",
        // E: no stamp-duty value then, so 22,00,000 stands; 90,00,000 - 82,72,000; 20 % of 7,28,000
        "2001-04-01, 2200000,        , 2200000, 6800000,  728000, 145600",
        // F: below the price, taken all the same (the option is the taxpayer's); 12.5 % of 82,00,000
        "2001-04-01,  800000,        ,  800000, 8200000, 5992000, 1025000",
        // G: valued the day before the base date, so the price stands
        "2001-03-31, 2500000, 2000000, 1070000, 7930000, 4976800, 991250"
    })
    void headOf_whenAValuationIsEntered_takesItAsTheCostOnlyForTheBaseDate(LocalDate valuedOn, Double value,
            Double stampDutyValue, String cost, String gain, String indexed, String tax) {
        // Given
        PropertyValuation valuation = valuedOn == null ? null : new PropertyValuation(valuedOn, value, stampDutyValue);

        // When
        CapitalGainsHead head = headOf(runOf(2025, plot1998(2025, valuation)));

        // Then
        assertThat(head.bucketOutcomes()).singleElement().extracting(BucketOutcome::costOfAcquisition)
                .isEqualTo(Money.of(cost));
        assertThat(head.part(LONG_TERM_OTHER)).isEqualTo(Money.of(gain));
        assertThat(indexedGainOf(head)).isEqualTo(Money.of(indexed));
        assertThat(longTermTaxOn(head)).isEqualTo(Money.of(tax));
    }

    @Test
    void headOf_whenCaseDIsSoldInTaxYear2026_indexesTheValueToThatYear() {
        // Given / When — 90,00,000 - 20,00,000 x 384/100 (76,80,000)
        CapitalGainsHead head = headOf(runOf(2026, plot1998(2026, caseD())));

        // Then
        assertThat(head.part(LONG_TERM_OTHER)).isEqualTo(Money.of("7000000"));
        assertThat(indexedGainOf(head)).isEqualTo(Money.of("1320000"));
    }

    @Test
    void trace_whenTheValueIsTaken_namesTheCapAndLeavesThePurchaseChargesUndeducted() {
        // Given / When
        NodeResult result = runOf(2025, plot1998(2025, caseD()));

        // Then — one line for the value, from the price with its charges (10,70,000) to the capped 20,00,000; the stamp
        // duty and registration lines deduct nothing, being part of the cost the value replaced
        assertThat(result.trace()).filteredOn(line -> line.rule().equals(OPTION)).singleElement()
                .satisfies(line -> {
                    assertThat(line.in()).isEqualTo(new MoneyValue(Money.of("1070000")));
                    assertThat(line.out()).isEqualTo(new MoneyValue(Money.of("2000000")));
                    assertThat(line.reason().orElseThrow().code().value()).isEqualTo("CG_FAIR_MARKET_VALUE_CAPPED");
                });
        assertThat(result.trace()).filteredOn(line -> line.rule().equals(CHARGE_COST))
                .hasSize(2)
                .allSatisfy(line -> {
                    assertThat(line.out()).isEqualTo(new MoneyValue(Money.ZERO));
                    assertThat(line.reason().orElseThrow().code().value()).isEqualTo("CG_CHARGE_IN_FAIR_MARKET_VALUE");
                });
        assertThat(valueNotices(result)).isEmpty();
    }

    @Test
    void notices_whenNoValueIsEnteredForLandHeldBeforeTheBaseDate_sayTheValueMayBeTaken() {
        // Given / When
        NodeResult result = runOf(2025, plot1998(2025, null));

        // Then
        assertThat(valueNotices(result)).singleElement().asString().contains("may be taken as its cost of acquisition")
                .contains("no more than its stamp-duty value then");
    }

    @Test
    void notices_whenTheValueTakenIsBelowThePrice_sayItRaisesTheTax() {
        // Given / When — case F
        NodeResult result = runOf(2025, plot1998(2025, new PropertyValuation(BASE_DATE, 800000, null)));

        // Then
        assertThat(valueNotices(result)).singleElement().asString().contains("raises the tax");
    }

    @Test
    void notices_whenTheValueIsForAnotherDay_sayThePriceStands() {
        // Given / When — case G
        NodeResult result = runOf(2025, plot1998(2025, new PropertyValuation(LocalDate.of(2001, 3, 31), 2500000,
                2000000.0)));

        // Then
        assertThat(valueNotices(result)).singleElement().asString().contains("only one for 2001-04-01");
    }

    @Test
    void headOf_whenLandBoughtAfterTheBaseDateCarriesAValue_keepsThePriceAndSaysWhy() {
        // Given / When — bought 2005-06-01 for 40,00,000 with a value entered: no row reaches it
        NodeResult result = runOf(2025, sale(LocalDate.of(2005, 6, 1), 4000000, 2025, caseD()));
        CapitalGainsHead head = headOf(result);

        // Then — 90,00,000 - 40,00,000 - 70,000
        assertThat(head.part(LONG_TERM_OTHER)).isEqualTo(Money.of("4930000"));
        assertThat(result.trace()).extracting(TraceLine::rule).doesNotContain(OPTION);
        assertThat(result.annotations()).flatExtracting(TraceAnnotation::notices)
                .filteredOn(notice -> notice.relatedRules().isEmpty()).singleElement()
                .extracting(Notice::message).asString().contains("is not taken");
    }

    /** TY 2025-26's long-term tax on {@code head} beside 10,00,000 at slab rates, so no shortfall reaches the gain. */
    private static Money longTermTaxOn(CapitalGainsHead head) {
        TaxYearId taxYear = TaxYearId.of(2025);
        RulePack pack = new ClasspathRulePackProvider("rulepacks", Set.of(taxYear),
                new JsonPackAssembler(LockedInstruments.of(taxYear))).load(taxYear);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        Individual person = new Individual(taxYear.endsOn().minusYears(40).minusMonths(6), ResidentialStatus.RESIDENT,
                Optional.empty(), Optional.empty());
        EngineInputs inputs = new EngineInputs(taxYear, FIRST_SCHEDULE_RATES,
                TemporalContext.forTaxYear(taxYear, taxYear.startsOn().plusMonths(5)), plain.entered(), person,
                plain.family(), plain.ledgers(), plain.elections(), plain.capitalGains(), plain.filing());
        Money totalIncome = Money.of("1000000").plus(head.total());
        TaxByBasis tax = (TaxByBasis) NodeHarness.with(pack).regime(FIRST_SCHEDULE_RATES).inputs(inputs)
                .given(NodeIds.ROUND_TOTALINCOME, totalIncome)
                .given(NodeIds.SETOFF, new HeadsAfterSetOff(totalIncome, head.parts(), head.indexedGains()))
                .run(new TaxByBasisNode()).value();
        return tax.at(LONG_OTHER);
    }
}
