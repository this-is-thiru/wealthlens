package com.thiru.wealthlens.taxplanning.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.dto.PropertySaleRequest;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.service.InstrumentBondFactsService;
import com.thiru.wealthlens.portfolio.service.InstrumentBusinessTrustService;
import com.thiru.wealthlens.portfolio.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.service.InstrumentMaturityService;
import com.thiru.wealthlens.portfolio.service.InstrumentValuationService;
import com.thiru.wealthlens.portfolio.service.PropertySaleService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.taxengine.input.CapitalGainsInput;
import com.thiru.wealthlens.taxengine.input.EngineInputs;
import com.thiru.wealthlens.taxengine.input.Individual;
import com.thiru.wealthlens.taxengine.node.TaxByBasisNode;
import com.thiru.wealthlens.taxengine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.taxengine.pipeline.HeadsAfterSetOff;
import com.thiru.wealthlens.taxengine.pipeline.NodeResult;
import com.thiru.wealthlens.taxengine.pipeline.SpecialRateId;
import com.thiru.wealthlens.taxengine.pipeline.TaxByBasis;
import com.thiru.wealthlens.taxengine.rules.condition.ResidentialStatus;
import com.thiru.wealthlens.taxengine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.taxengine.rules.generated.NodeIds;
import com.thiru.wealthlens.taxengine.rules.id.RegimeCode;
import com.thiru.wealthlens.taxengine.rules.id.RuleId;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxengine.rules.pack.RulePack;
import com.thiru.wealthlens.taxengine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.taxengine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.taxengine.test.CapitalGainsHarness;
import com.thiru.wealthlens.taxengine.test.LockedInstruments;
import com.thiru.wealthlens.taxengine.test.NodeHarness;
import com.thiru.wealthlens.taxengine.trace.Notice;
import com.thiru.wealthlens.taxengine.trace.Severity;
import com.thiru.wealthlens.testsupport.TradeHolders;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * A land sale's stamp duty value from its request to the gain and the tax (2025 s.78(1), (1)(b); 1961 s.50C(1) and its
 * third proviso; W-088g6): the value stands in for a price below it only beyond the Acts' 110 per cent, each sale is
 * compared alone, and a sale stored without a value is computed on its price with a notice.
 *
 * <p>Every figure is worked by hand in {@code docs/modules/taxplanning.md} §11 (W-088g6): a plot bought 2015-06-01 for
 * 40,00,000, sold for 90,00,000 — so 110 per cent of the price is 99,00,000.
 */
@ExtendWith(MockitoExtension.class)
class StampDutyValueTest {

    private static final String EMAIL = "user@example.com";

    private static final CapitalGainsPart LONG_TERM_OTHER = new CapitalGainsPart("LONG_TERM_OTHER");

    private static final RegimeCode FIRST_SCHEDULE_RATES = new RegimeCode("FIRST_SCHEDULE_RATES");

    private static final SpecialRateId LONG_OTHER = new SpecialRateId("RATE_CG_LONG_OTHER");

    private static final RuleId DEEMING = new RuleId("CG-FULL-VALUE-STAMPDUTY");

    @Mock
    private TradeOutcomeRepository tradeOutcomeRepository;

    private static PropertySaleRequest sale(String name, int year, double price, Double stampDutyValue) {
        PropertySaleRequest request = new PropertySaleRequest();
        request.setPropertyName(name);
        request.setAcquiredOn(LocalDate.of(2015, 6, 1));
        request.setCostRupees(4000000);
        request.setTransferredOn(LocalDate.of(year, 9, 1));
        request.setConsiderationRupees(price);
        request.setStampDutyValueRupees(stampDutyValue);
        return request;
    }

    /** The engine's run over the rows {@code requests} save, each changed by {@code stored} as it would be stored. */
    private NodeResult runOf(int year, Consumer<TradeOutcomeEntity> stored, PropertySaleRequest... requests) {
        PropertySaleService service = new PropertySaleService(tradeOutcomeRepository, TradeHolders.ownHolderOnly());
        Arrays.stream(requests).forEach(request -> service.recordSale(UserMail.from(EMAIL), request));
        ArgumentCaptor<TradeOutcomeEntity> saved = ArgumentCaptor.forClass(TradeOutcomeEntity.class);
        verify(tradeOutcomeRepository, times(requests.length)).save(saved.capture());
        saved.getAllValues().forEach(stored);
        when(tradeOutcomeRepository.findByEmailAndSellDateBetween(eq(EMAIL), any(), any())).thenReturn(saved.getAllValues());
        CapitalGainsInput input = new CapitalGainsAdapter(new CapitalGainsSummaryService(tradeOutcomeRepository,
                mock(InstrumentFundSharesService.class), mock(InstrumentBondFactsService.class), mock(InstrumentBusinessTrustService.class), mock(InstrumentMaturityService.class),
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                mock(InstrumentValuationService.class), mock(SecurityMovementRepository.class), mock(TransactionRepository.class)), mock(HeldTradeService.class))
                .inputFor(EMAIL, TradeHolders.PORTFOLIO_HOLDER, TaxYearId.of(year));
        return CapitalGainsHarness.run(year, input);
    }

    private NodeResult runOf(int year, PropertySaleRequest... requests) {
        return runOf(year, row -> { }, requests);
    }

    private static CapitalGainsHead headOf(NodeResult result) {
        return (CapitalGainsHead) result.value();
    }

    /** Each notice's rule and severity. */
    private static Map<RuleId, Severity> severities(NodeResult result) {
        return result.annotations().stream().flatMap(annotation -> annotation.notices().stream())
                .collect(Collectors.toMap(notice -> notice.relatedRules().getFirst(), Notice::severity));
    }

    @ParameterizedTest(name = "TY {0}-{0}+1: stamp duty value {1} -> gain {2}")
    @CsvSource({
        "2025, 8000000, 5000000",
        "2025, 9900000, 5000000",
        "2025, 9900001, 5900001",
        "2025, 10000000, 6000000",
        "2026, 9900000, 5000000",
        "2026, 10000000, 6000000"
    })
    void headOf_whenTheStampDutyValueIsEntered_measuresTheGainFromTheFullValue(int year, double value, String gain) {
        // Given / When
        NodeResult result = runOf(year, sale("Plot 7", year, 9000000, value));

        // Then — the price stands below it and up to 110 per cent of it; beyond, the value is the full value
        assertThat(headOf(result).part(LONG_TERM_OTHER)).isEqualTo(Money.of(gain));
        assertThat(result.trace()).filteredOn(line -> line.rule().equals(DEEMING)).hasSize(1);
    }

    @Test
    void taxOnTheSale_whenTheStampDutyValueIsTaken_theTwelveAndAHalfPerCentLimbIsTheLesser() {
        // Given — gain 60,00,000; indexed: 1,00,00,000 - 40,00,000 x 376 / 254 = 40,78,740.16, 20 per cent 8,15,748.03
        CapitalGainsHead head = headOf(runOf(2025, sale("Plot 7", 2025, 9000000, 10000000.0)));

        // When
        Money tax = longTermTaxOn(head);

        // Then — 12.5 per cent of 60,00,000; on the price alone it would be 6,25,000
        assertThat(tax).isEqualTo(Money.of("750000"));
    }

    @Test
    void headOf_whenTwoPlotsAreSoldOnOneDay_comparesEachWithItsOwnPrice() {
        // Given — both bought 2015-06-01 and sold 2025-09-01 with a value of 1,00,00,000: Plot 7 for 90,00,000 (beyond
        // 99,00,000, so 1,00,00,000 is taken, gain 60,00,000), Plot 8 for 95,00,000 (within 1,04,50,000, gain 55,00,000).
        // Summed they would be 1,85,00,000 against one value, and the gain 1,05,00,000.
        NodeResult result = runOf(2025, sale("Plot 7", 2025, 9000000, 10000000.0),
                sale("Plot 8", 2025, 9500000, 10000000.0));

        // Then
        assertThat(headOf(result).part(LONG_TERM_OTHER)).isEqualTo(Money.of("11500000"));
    }

    @ParameterizedTest
    @ValueSource(ints = {2025, 2026})
    void headOf_whenASaleWasStoredWithoutAStampDutyValue_keepsThePriceAndSaysSo(int year) {
        // Given / When — a row written before V27 has no value
        NodeResult result = runOf(year, row -> row.setStampDutyValue(null), sale("Plot 7", year, 9000000, 10000000.0));

        // Then — the figure may be too low, so the notice is ACTION_REQUIRED
        assertThat(headOf(result).part(LONG_TERM_OTHER)).isEqualTo(Money.of("5000000"));
        assertThat(severities(result)).containsExactlyInAnyOrderEntriesOf(Map.of(DEEMING, Severity.ACTION_REQUIRED));
        assertThat(result.trace()).noneMatch(line -> line.rule().equals(DEEMING));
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
