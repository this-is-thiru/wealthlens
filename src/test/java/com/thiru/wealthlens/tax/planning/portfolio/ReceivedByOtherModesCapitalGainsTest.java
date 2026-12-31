package com.thiru.wealthlens.tax.planning.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentValuationService;
import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.trade.dto.PropertyPreviousOwner;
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
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * A land sale received on an HUF partition, a company's liquidation or a firm's dissolution (2025 s.73(1) Table Sl. 1(c),
 * (f) with s.70(1)(a); 1961 s.49(1)(i), (iii)(b), (c); W-453c): costed and held as its previous owner's, as a gift is
 * (W-226) — a dissolution only where received before 1-4-1987 and only under the 1961 Act (D-1220 C2a); and a liquidation
 * the seller was assessed on at its fair market value on the date of distribution (2025 s.90(9)(c); 1961 s.55(2)(b)(iii)),
 * entered as a valuation dated the day received (C3a), its whole cost (C6a), held from that day (C5a).
 *
 * <p>Every figure is worked by hand in {@code plans/W-453c.md (tag docs-history-m6)} and {@code docs/modules/taxplanning.md} §11 (W-453c), from
 * the shipped Cost Inflation Index: 2001-02 100, 2003-04 109, 2019-20 289, 2025-26 376, 2026-27 384. Each sale is on 1-10
 * of its tax year for 1,00,00,000, at that stamp-duty value.
 */
@ExtendWith(MockitoExtension.class)
class ReceivedByOtherModesCapitalGainsTest {

    private static final String EMAIL = "user@example.com";

    private static final CapitalGainsPart LONG_TERM_OTHER = new CapitalGainsPart("LONG_TERM_OTHER");

    private static final RegimeCode FIRST_SCHEDULE_RATES = new RegimeCode("FIRST_SCHEDULE_RATES");

    private static final SpecialRateId LONG_OTHER = new SpecialRateId("RATE_CG_LONG_OTHER");

    private static final RuleId DISTRIBUTION = new RuleId("CG-COST-LIQUIDATION-VALUE");

    private static final RuleId PREVIOUS_OWNER = new RuleId("CG-COST-PREVIOUS-OWNER");

    private static final LocalDate RECEIVED = LocalDate.of(2019, 8, 1);

    @Mock
    private TradeOutcomeRepository tradeOutcomeRepository;

    /** Received by {@code mode} on {@code receivedOn} from a previous owner who paid {@code cost} on {@code ownerOn}. */
    private static PropertySaleRequest received(AcquisitionMode mode, LocalDate receivedOn, LocalDate ownerOn, double cost,
            int year) {
        PropertySaleRequest request = new PropertySaleRequest();
        request.setPropertyName("Plot 11");
        request.setAcquisitionMode(mode);
        request.setAcquiredOn(receivedOn);
        request.setPreviousOwner(new PropertyPreviousOwner(ownerOn, cost, null, Map.of(), List.of()));
        request.setTransferredOn(LocalDate.of(year, 10, 1));
        request.setConsiderationRupees(10000000);
        request.setStampDutyValueRupees(10000000.0);
        return request;
    }

    /** Case H: the family bought it on 1-7-2003 for 20,00,000; partitioned 1-8-2019. */
    private static PropertySaleRequest partition(int year) {
        return received(AcquisitionMode.PARTITION, RECEIVED, LocalDate.of(2003, 7, 1), 2000000, year);
    }

    /** Case L0: the company bought it on 1-7-2003 for 20,00,000; distributed on its liquidation 1-8-2019. */
    private static PropertySaleRequest liquidation() {
        return received(AcquisitionMode.LIQUIDATION, RECEIVED, LocalDate.of(2003, 7, 1), 2000000, 2025);
    }

    /** Case L: case L0, its value of 60,00,000 on {@code valuedOn} entered. */
    private static PropertySaleRequest liquidationValued(LocalDate valuedOn) {
        PropertySaleRequest request = liquidation();
        request.setValuation(new PropertyValuation(valuedOn, 6000000, null));
        return request;
    }

    /** Case X: the firm bought it on 1-6-1980 for 1,00,000; distributed on its dissolution on {@code receivedOn}. */
    private static PropertySaleRequest dissolution(LocalDate receivedOn, int year) {
        return received(AcquisitionMode.DISSOLUTION, receivedOn, LocalDate.of(1980, 6, 1), 100000, year);
    }

    private CapitalGainsInput inputOf(int year, PropertySaleRequest request) {
        PropertySaleService service = new PropertySaleService(tradeOutcomeRepository, TradeHolders.ownHolderOnly(), Clock.systemUTC());
        service.recordSale(UserMail.from(EMAIL), request);
        ArgumentCaptor<TradeOutcomeEntity> saved = ArgumentCaptor.forClass(TradeOutcomeEntity.class);
        verify(tradeOutcomeRepository, times(1)).save(saved.capture());
        when(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndSellDateBetween(eq(EMAIL), any(), any(), any())).thenReturn(saved.getAllValues());
        return new CapitalGainsAdapter(new CapitalGainsSummaryService(tradeOutcomeRepository,
                mock(InstrumentFundSharesService.class), mock(InstrumentService.class),
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                mock(InstrumentValuationService.class), mock(SecurityMovementRepository.class), mock(TransactionRepository.class)), mock(HeldTradeService.class), mock(InstrumentService.class), mock(TaxLaw.class))
                .inputFor(EMAIL, TradeHolders.PORTFOLIO_HOLDER, TaxYearId.of(year));
    }

    private NodeResult runOf(int year, PropertySaleRequest request) {
        return CapitalGainsHarness.run(year, inputOf(year, request));
    }

    private static CapitalGainsHead headOf(NodeResult result) {
        return (CapitalGainsHead) result.value();
    }

    private static Money indexedGainOf(CapitalGainsHead head) {
        return head.indexedGains().get(LONG_TERM_OTHER).getFirst().indexedGain();
    }

    @Test
    void headOf_whenReceivedOnAPartition_takesTheFamilysCostAndDate() {
        // Given / When — case H
        CapitalGainsHead head = headOf(runOf(2025, partition(2025)));

        // Then — 20,00,000 x 376/109 = 68,99,082.57; 20 % of 31,00,917.43, the lesser of it and 12.5 % of 80,00,000
        assertThat(head.bucketOutcomes()).singleElement().extracting(BucketOutcome::costOfAcquisition)
                .isEqualTo(Money.of("2000000"));
        assertThat(head.part(LONG_TERM_OTHER)).isEqualTo(Money.of("8000000"));
        assertThat(indexedGainOf(head)).isEqualTo(Money.of("3100917.43"));
        assertThat(longTermTaxOn(head)).isEqualTo(Money.of("620183.49"));
    }

    @Test
    void headOf_whenReceivedOnALiquidationTaxedThen_takesTheValueOnTheDateOfDistribution() {
        // Given / When — case L
        NodeResult result = runOf(2025, liquidationValued(RECEIVED));
        CapitalGainsHead head = headOf(result);

        // Then — cost 60,00,000, held from 2019-20: x 376/289 = 78,06,228.37; 20 % of 21,93,771.63 (4,38,754.33), the
        // lesser of it and 12.5 % of 40,00,000 (5,00,000)
        assertThat(head.bucketOutcomes()).singleElement().extracting(BucketOutcome::costOfAcquisition)
                .isEqualTo(Money.of("6000000"));
        assertThat(head.part(LONG_TERM_OTHER)).isEqualTo(Money.of("4000000"));
        assertThat(indexedGainOf(head)).isEqualTo(Money.of("2193771.63"));
        assertThat(longTermTaxOn(head)).isEqualTo(Money.of("438754.33"));
        assertThat(result.trace()).noneMatch(line -> line.rule().equals(PREVIOUS_OWNER));
        assertThat(noticesOf(result)).isEmpty();
    }

    @Test
    void headOf_whenALiquidationHasNoValueEntered_takesTheCompanysCost() {
        // Given / When — case L0: as case H
        CapitalGainsHead head = headOf(runOf(2025, liquidation()));

        // Then
        assertThat(longTermTaxOn(head)).isEqualTo(Money.of("620183.49"));
    }

    @Test
    void headOf_whenALiquidationIsValuedForAnotherDay_takesTheCompanysCostAndSaysSo() {
        // Given / When — case L dated a month after the distribution
        NodeResult result = runOf(2025, liquidationValued(RECEIVED.plusMonths(1)));

        // Then — the company's cost, as case H, and the value is not taken
        assertThat(longTermTaxOn(headOf(result))).isEqualTo(Money.of("620183.49"));
        assertThat(result.trace()).noneMatch(line -> line.rule().equals(DISTRIBUTION));
        assertThat(noticesOf(result)).anyMatch(message -> message.contains("fair market value entered for this sale is not"
                + " taken"));
    }

    @Test
    void headOf_whenReceivedOnADissolutionBeforeApril1987_takesTheFirmsCost() {
        // Given / When — case X: dissolved 1-3-1986
        CapitalGainsHead head = headOf(runOf(2025, dissolution(LocalDate.of(1986, 3, 1), 2025)));

        // Then — 1,00,000 indexed from 2001-02: 3,76,000; 12.5 % of 99,00,000, the lesser of it and 20 % of 96,24,000
        assertThat(head.part(LONG_TERM_OTHER)).isEqualTo(Money.of("9900000"));
        assertThat(indexedGainOf(head)).isEqualTo(Money.of("9624000"));
        assertThat(longTermTaxOn(head)).isEqualTo(Money.of("1237500"));
    }

    @Test
    void headOf_whenReceivedOnADissolutionFromApril1987_doesNotTakeTheFirmAndSaysSo() {
        // Given / When — case X1: dissolved 1-6-1987
        NodeResult result = runOf(2025, dissolution(LocalDate.of(1987, 6, 1), 2025));

        // Then — a nil cost of the seller's own: 12.5 % of 1,00,00,000
        assertThat(longTermTaxOn(headOf(result))).isEqualTo(Money.of("1250000"));
        assertThat(result.trace()).noneMatch(line -> line.rule().equals(PREVIOUS_OWNER));
        assertThat(noticesOf(result)).anyMatch(message -> message.contains("previous owner entered for this sale is not"
                + " taken"));
    }

    @Test
    void headOf_whenADissolutionIsSoldInTaxYear2026_doesNotTakeTheFirmAndSaysSo() {
        // Given / When — case X2: the 2025 Act lists no dissolution
        NodeResult result = runOf(2026, dissolution(LocalDate.of(1986, 3, 1), 2026));

        // Then — a nil cost of the seller's own
        assertThat(headOf(result).part(LONG_TERM_OTHER)).isEqualTo(Money.of("10000000"));
        assertThat(noticesOf(result)).anyMatch(message -> message.contains("previous owner entered for this sale is not"
                + " taken"));
    }

    @Test
    void headOf_whenThePartitionIsSoldInTaxYear2026_indexesToThatYear() {
        // Given / When — case D: 20,00,000 x 384/109 = 70,45,871.56
        CapitalGainsHead head = headOf(runOf(2026, partition(2026)));

        // Then
        assertThat(indexedGainOf(head)).isEqualTo(Money.of("2954128.44"));
    }

    @Test
    void trace_whenTheLiquidationValueIsTaken_namesItsRowFromThePriceToTheValue() {
        // Given / When
        NodeResult result = runOf(2025, liquidationValued(RECEIVED));

        // Then
        assertThat(result.trace()).filteredOn(line -> line.rule().equals(DISTRIBUTION)).singleElement()
                .satisfies(line -> {
                    assertThat(line.in()).isEqualTo(new MoneyValue(Money.ZERO));
                    assertThat(line.out()).isEqualTo(new MoneyValue(Money.of("6000000")));
                    assertThat(line.reason().orElseThrow().code().value()).isEqualTo("CG_COST_LIQUIDATION_VALUE_TAKEN");
                });
    }

    private static List<String> noticesOf(NodeResult result) {
        return result.annotations().stream().flatMap(annotation -> annotation.notices().stream())
                .map(Notice::message).toList();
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
