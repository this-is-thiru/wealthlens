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
import com.thiru.wealthlens.portfolio.trade.dto.PropertyImprovement;
import com.thiru.wealthlens.portfolio.trade.dto.PropertySaleRequest;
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
import com.thiru.wealthlens.testsupport.TradeHolders;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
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
 * A land sale's improvements from its request to the gain, the cap's indexed measure and the tax (2025 s.72(1)(b), (8)(c),
 * s.90(1)(b); 1961 s.48(ii), Explanation (iv), s.55(1)(b)(2); W-088g7): each improvement made on or after 1-4-2001 is
 * deducted, and indexed from its own year.
 *
 * <p>Every figure is worked by hand in {@code docs/modules/taxplanning.md} §11 (W-088g7), from the shipped Cost Inflation
 * Index: 2001-02 100, 2005-06 117, 2015-16 254, 2018-19 280, 2025-26 376, 2026-27 384.
 */
@ExtendWith(MockitoExtension.class)
class CostOfImprovementCapitalGainsTest {

    private static final String EMAIL = "user@example.com";

    private static final CapitalGainsPart LONG_TERM_OTHER = new CapitalGainsPart("LONG_TERM_OTHER");

    private static final RegimeCode FIRST_SCHEDULE_RATES = new RegimeCode("FIRST_SCHEDULE_RATES");

    private static final SpecialRateId LONG_OTHER = new SpecialRateId("RATE_CG_LONG_OTHER");

    private static final RuleId COUNTING = new RuleId("CG-COST-IMPROVEMENT");

    @Mock
    private TradeOutcomeRepository tradeOutcomeRepository;

    /** A plot bought on {@code bought} for {@code cost}, sold on {@code sold} for 90,00,000 at that stamp duty value. */
    private static PropertySaleRequest sale(LocalDate bought, double cost, LocalDate sold, PropertyImprovement... spent) {
        PropertySaleRequest request = new PropertySaleRequest();
        request.setPropertyName("Plot 7");
        request.setAcquiredOn(bought);
        request.setCostRupees(cost);
        request.setTransferredOn(sold);
        request.setConsiderationRupees(9000000);
        request.setStampDutyValueRupees(9000000.0);
        request.setImprovements(List.of(spent));
        return request;
    }

    /** Case A: bought 2015-04-10 for 40,00,000, improved 2018-09-15 for 10,00,000, sold on 1 June of {@code year}. */
    private static PropertySaleRequest caseA(int year) {
        return sale(LocalDate.of(2015, 4, 10), 4000000, LocalDate.of(year, 6, 1),
                new PropertyImprovement(LocalDate.of(2018, 9, 15), 1000000));
    }

    /** Case B: bought 1998-05-01 for 10,00,000, improved for 2,00,000 in 1999 and 5,00,000 in 2005, sold 2025-06-01. */
    private static PropertySaleRequest caseB() {
        return sale(LocalDate.of(1998, 5, 1), 1000000, LocalDate.of(2025, 6, 1),
                new PropertyImprovement(LocalDate.of(1999, 6, 1), 200000),
                new PropertyImprovement(LocalDate.of(2005, 7, 1), 500000));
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

    @ParameterizedTest(name = "TY {0}-{0}+1: gain {1}, indexed {2}")
    @CsvSource({
        "2025, 4000000, 1735883.02",
        "2026, 4000000, 1581327.34"
    })
    void headOf_whenAnImprovementIsEntered_deductsItAndIndexesItFromItsOwnYear(int year, String gain, String indexed) {
        // Given / When — 2025: 90,00,000 - 40,00,000 x 376/254 (59,21,259.84) - 10,00,000 x 376/280 (13,42,857.14);
        // 2026: 90,00,000 - 40,00,000 x 384/254 (60,47,244.09) - 10,00,000 x 384/280 (13,71,428.57)
        CapitalGainsHead head = headOf(runOf(year, caseA(year)));

        // Then — 90,00,000 - 40,00,000 - 10,00,000; today 50,00,000
        assertThat(head.part(LONG_TERM_OTHER)).isEqualTo(Money.of(gain));
        assertThat(indexedGainOf(head)).isEqualTo(Money.of(indexed));
        assertThat(head.bucketOutcomes()).singleElement().extracting(BucketOutcome::costOfImprovement)
                .isEqualTo(Money.of("1000000"));
    }

    @Test
    void taxOnTheSale_whenAnImprovementIsDeducted_theIndexedLimbIsTheLesser() {
        // Given — 12.5 per cent of 40,00,000 is 5,00,000; 20 per cent of 17,35,883.02 is 3,47,176.60
        CapitalGainsHead head = headOf(runOf(2025, caseA(2025)));

        // When
        Money tax = longTermTaxOn(head);

        // Then — today, without the improvement, 6,25,000
        assertThat(tax).isEqualTo(Money.of("347176.60"));
    }

    @Test
    void headOf_whenAnImprovementPredatesTheFloor_leavesItOutAndSaysWhy() {
        // Given / When
        NodeResult result = runOf(2025, caseB());
        CapitalGainsHead head = headOf(result);

        // Then — 90,00,000 - 10,00,000 - 5,00,000; indexed 90,00,000 - 10,00,000 x 376/100 - 5,00,000 x 376/117
        // (16,06,837.61); the 1999 spending is not deducted
        assertThat(head.part(LONG_TERM_OTHER)).isEqualTo(Money.of("7500000"));
        assertThat(indexedGainOf(head)).isEqualTo(Money.of("3633162.39"));
        assertThat(head.bucketOutcomes()).singleElement().extracting(BucketOutcome::costOfImprovement)
                .isEqualTo(Money.of("500000"));
        assertThat(result.trace()).filteredOn(line -> line.rule().equals(COUNTING))
                .extracting(line -> line.reason().orElseThrow().code().value())
                .containsExactly("CG_IMPROVEMENT_BEFORE_FLOOR", "CG_IMPROVEMENT_TAKEN");
        assertThat(longTermTaxOn(head)).isEqualTo(Money.of("726632.48"));
    }

    @ParameterizedTest(name = "improved {0}: gain {1}")
    @CsvSource({
        "2001-03-31, 8000000",
        "2001-04-01, 7900000"
    })
    void headOf_whenAnImprovementFallsAtTheFloor_countsFromTheFloorDateOn(LocalDate improvedOn, String gain) {
        // Given / When — bought 1998 for 10,00,000, improved for 1,00,000, sold for 90,00,000
        CapitalGainsHead head = headOf(runOf(2025, sale(LocalDate.of(1998, 5, 1), 1000000, LocalDate.of(2025, 6, 1),
                new PropertyImprovement(improvedOn, 100000))));

        // Then
        assertThat(head.part(LONG_TERM_OTHER)).isEqualTo(Money.of(gain));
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
