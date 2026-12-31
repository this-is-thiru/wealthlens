package com.thiru.wealthlens.tax.planning.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.PreviousOwnerAcquisition;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.FundShares;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentValuation.Basis;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentValuationService;
import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.node.CapitalGainsNode;
import com.thiru.wealthlens.tax.engine.pipeline.BucketOutcome;
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.rules.definition.GrandfatheredCost;
import com.thiru.wealthlens.tax.engine.rules.generated.RuleIds;
import com.thiru.wealthlens.tax.engine.rules.id.RuleId;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.json.JsonPackAssembler;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.rules.pack.RulePack;
import com.thiru.wealthlens.tax.engine.rules.pack.RuleRow;
import com.thiru.wealthlens.tax.engine.rules.temporal.RuleVersion;
import com.thiru.wealthlens.tax.engine.rules.temporal.TemporalContext;
import com.thiru.wealthlens.tax.engine.rules.timeline.ClasspathRulePackProvider;
import com.thiru.wealthlens.tax.engine.test.CapitalGainsHarness;
import com.thiru.wealthlens.tax.engine.test.LockedInstruments;
import com.thiru.wealthlens.tax.engine.test.NodeHarness;
import com.thiru.wealthlens.testsupport.TradeHolders;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Hand-worked W-586d examples through the portfolio summary, adapter, and shipped rule packs. */
class GrandfatheredCapitalGainsTest {

    private static final String EMAIL = "user@example.com";
    private static final String INFY = "INFY";
    private static final LocalDate BOUGHT = LocalDate.of(2016, 6, 1);
    private static final LocalDate VALUED = LocalDate.of(2018, 1, 31);

    @ParameterizedTest
    @CsvSource({"2025, 1000, 1600, 4500", "2025, 1000, 1100, 0", "2025, 1300, 1600, 3000", "2026, 1000, 1600, 4500"})
    void compute_whenASaleQualifies_usesTheHighestAllowedCost(int year, double buy, double sell, String expected) {
        TradeOutcomeEntity sale = sale("one", year, buy, sell, 10, BOUGHT);

        assertThat(compute(year, 1150.0, List.of(sale)).total()).isEqualTo(Money.of(expected));
    }

    @Test
    void compute_whenAcquisitionIsOnTheCutoff_computesOnOriginalCost() {
        TradeOutcomeEntity sale = sale("one", 2025, 1000, 1600, 10, VALUED.plusDays(1));

        assertThat(compute(2025, 1150.0, List.of(sale)).total()).isEqualTo(Money.of("6000"));
    }

    @Test
    void compute_whenARequiredValuationIsMissing_namesTheStockAndDate() {
        TradeOutcomeEntity sale = sale("one", 2025, 1000, 1600, 10, BOUGHT);

        assertThatThrownBy(() -> compute(2025, null, List.of(sale))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(INFY).hasMessageContaining(VALUED.toString());
    }

    @Test
    void compute_whenSameDaySalesHaveARegisteredValue_usesEachRowsConsideration() {
        List<TradeOutcomeEntity> sales = List.of(sale("one", 2025, 100, 120, 1, BOUGHT),
                sale("two", 2025, 100, 180, 1, BOUGHT));

        CapitalGainsHead head = compute(2025, 150.0, sales);

        assertThat(head.total()).isEqualTo(Money.of("30"));
        assertThat(head.bucketOutcomes()).extracting(BucketOutcome::gain).containsExactly(Money.ZERO, Money.of("30"));
    }

    @Test
    void input_whenSameDaySalesHaveNoRegisteredValue_groupsThem() {
        List<TradeOutcomeEntity> sales = List.of(sale("one", 2025, 100, 120, 1, BOUGHT),
                sale("two", 2025, 100, 180, 1, BOUGHT));

        assertThat(input(2025, null, sales).buckets()).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({"2:1, 50, 120, 2, 90", "5:1, 20, 40, 10, 100"})
    void compute_whenTheLotWasSplit_usesTheValueOnTheSoldUnitBasis(String ratio, double buy, double sell,
                                                                  double units, String expected) {
        TradeOutcomeEntity sale = sale("one", 2025, buy, sell, units, BOUGHT);
        sale.setAppliedCorporateActions(List.of(action(CorporateActionType.STOCK_SPLIT, ratio)));

        assertThat(compute(2025, 150.0, List.of(sale)).total()).isEqualTo(Money.of(expected));
    }

    @Test
    void compute_whenABonusLotWasAllottedAfterTheCutoff_doesNotNeedAValue() {
        TradeOutcomeEntity sale = sale("one", 2025, 0, 120, 1, VALUED.plusMonths(2));
        sale.setAcquisitionMode(AcquisitionMode.CORPORATE_ACTION);
        sale.setAcquisitionCorporateAction(CorporateActionType.BONUS);

        assertThat(compute(2025, null, List.of(sale)).total()).isEqualTo(Money.of("120"));
    }

    @Test
    void compute_whenTheLotWasDemergedAfterValuation_namesTheStockAndAction() {
        TradeOutcomeEntity sale = sale("one", 2025, 100, 200, 1, BOUGHT);
        sale.setAppliedCorporateActions(List.of(action(CorporateActionType.DEMERGER, null)));

        assertThatThrownBy(() -> compute(2025, 150.0, List.of(sale))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(INFY).hasMessageContaining("DEMERGER");
    }

    @Test
    void compute_whenTheHistoricObservationIsNotListed_indexesTheCost() {
        // Given — FY 2016-17 (CII 264) to 2017-18 (CII 272): 100 * 272 / 264 = 103.03; gain = 200 - 103.03 = 96.97
        TradeOutcomeEntity sale = sale("one", 2025, 100, 200, 1, BOUGHT);
        InstrumentValuation unlisted = new InstrumentValuation(INFY, VALUED, null, Basis.NOT_LISTED, Optional.empty(), Optional.empty());

        // When
        CapitalGainsHead head = (CapitalGainsHead) CapitalGainsHarness
                .run(2025, inputWith(2025, List.of(unlisted), List.of(sale))).value();

        // Then
        assertThat(head.total()).isEqualTo(Money.of("96.97"));
    }

    @Test
    void compute_whenANotListedLotWasAGift_refusesNamingW599b() {
        // Given — a gifted share (TY 2026-27, ON_EXCHANGE so it reaches LONG_TERM_LISTED_EQUITY) not listed on 2018-01-31
        TradeOutcomeEntity sale = sale("one", 2026, 100, 200, 1, BOUGHT);
        sale.setAcquisitionMode(AcquisitionMode.GIFT);
        sale.setPreviousOwnerAcquisition(PreviousOwnerAcquisition.ON_EXCHANGE);
        sale.setBuyChargeBreakup(Map.of());
        InstrumentValuation unlisted = new InstrumentValuation(INFY, VALUED, null, Basis.NOT_LISTED, Optional.empty(), Optional.empty());

        // When / Then
        assertThatThrownBy(() -> CapitalGainsHarness.run(2026, inputWith(2026, List.of(unlisted), List.of(sale))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("W-599b")
                .hasMessageContaining("GIFT");
    }

    @Test
    void compute_whenOnlyAnotherDatesValueIsOnFile_namesTheRequiredDate() {
        TradeOutcomeEntity sale = sale("one", 2025, 100, 200, 1, BOUGHT);
        InstrumentValuation other = new InstrumentValuation(INFY, VALUED.plusDays(1), new BigDecimal("150"), Basis.QUOTED_HIGH, Optional.empty(), Optional.empty());

        assertThatThrownBy(() -> CapitalGainsHarness.run(2025, inputWith(2025, List.of(other), List.of(sale))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(VALUED.toString());
    }

    @Test
    void compute_whenTheRegisteredValueRoundsToNil_usesThePurchaseCost() {
        TradeOutcomeEntity sale = sale("one", 2025, 10, 20, 1, BOUGHT);

        assertThat(compute(2025, 0.001, List.of(sale)).total()).isEqualTo(Money.of("10"));
    }

    @Test
    void compute_whenBothExchangesAreOnFile_picksTheHigherExchangeHigh() {
        // Given — W-590 figure 1: 10 INFY bought 2016-06-01 at 1000, sold 2025-08-01 at 1600; NSE 1166.6, BSE 1166.00 -> cost 11666, gain 4334
        TradeOutcomeEntity sale = sale("one", 2025, 1000, 1600, 10, BOUGHT);
        List<InstrumentValuation> values = List.of(
                exchangeQuote("NSE", "1166.6", VALUED),
                exchangeQuote("BSE", "1166.00", VALUED));

        // When
        CapitalGainsHead head = (CapitalGainsHead) CapitalGainsHarness
                .run(2025, inputWith(2025, values, List.of(sale))).value();

        // Then
        assertThat(head.total()).isEqualTo(Money.of("4334"));
        assertThat(head.bucketOutcomes()).singleElement()
                .satisfies(outcome -> assertThat(outcome.costOfAcquisition()).isEqualTo(Money.of("11666")));
    }

    @Test
    void compute_whenOnlyBseIsOnFile_usesTheBseHigh() {
        // Given — W-590 figure 2: BSE only 1166.00 -> cost 11660, gain 4340
        TradeOutcomeEntity sale = sale("one", 2025, 1000, 1600, 10, BOUGHT);
        List<InstrumentValuation> values = List.of(exchangeQuote("BSE", "1166.00", VALUED));

        // When
        CapitalGainsHead head = (CapitalGainsHead) CapitalGainsHarness
                .run(2025, inputWith(2025, values, List.of(sale))).value();

        // Then
        assertThat(head.total()).isEqualTo(Money.of("4340"));
        assertThat(head.bucketOutcomes()).singleElement()
                .satisfies(outcome -> assertThat(outcome.costOfAcquisition()).isEqualTo(Money.of("11660")));
    }

    @Test
    void compute_whenAHandRowExistsBesideExchangeRows_usesTheHandRowAlone() {
        // Given — W-590 figure 3: hand row 1150 beside NSE 1166.6 and BSE 1166.00 -> cost 11500, gain 4500
        TradeOutcomeEntity sale = sale("one", 2025, 1000, 1600, 10, BOUGHT);
        List<InstrumentValuation> values = List.of(
                new InstrumentValuation(INFY, VALUED, new BigDecimal("1150"), Basis.QUOTED_HIGH, Optional.empty(), Optional.empty()),
                exchangeQuote("NSE", "1166.6", VALUED),
                exchangeQuote("BSE", "1166.00", VALUED));

        // When
        CapitalGainsHead head = (CapitalGainsHead) CapitalGainsHarness
                .run(2025, inputWith(2025, values, List.of(sale))).value();

        // Then
        assertThat(head.total()).isEqualTo(Money.of("4500"));
        assertThat(head.bucketOutcomes()).singleElement()
                .satisfies(outcome -> assertThat(outcome.costOfAcquisition()).isEqualTo(Money.of("11500")));
    }

    @Test
    void compute_whenExchangeQuoteIsWalkedBackToEarlierTradingDay_usesItWhenRuleAllowsAndRefusesOtherwise() {
        // Given — W-590 figure 4: NSE quoted 2018-01-29 only at 1166.6
        LocalDate priorDay = LocalDate.of(2018, 1, 29);
        TradeOutcomeEntity sale = sale("one", 2025, 1000, 1600, 10, BOUGHT);
        CapitalGainsInput cgInput = inputWith(2025, List.of(exchangeQuote("NSE", "1166.6", priorDay)), List.of(sale));

        // When — shipped pack has lastTradedBefore: true
        CapitalGainsHead head = (CapitalGainsHead) CapitalGainsHarness.run(2025, cgInput).value();

        // Then
        assertThat(head.total()).isEqualTo(Money.of("4334"));

        // When / Then — with lastTradedBefore: false the year refuses
        RulePack disallowPrior = packWithLastTradedBefore(TaxYearId.of(2025), false);
        EngineInputs plain = NodeHarness.plainTaxpayer();
        TaxYearId taxYear = TaxYearId.of(2025);
        EngineInputs engineInputs = new EngineInputs(taxYear, plain.regime(),
                TemporalContext.forTaxYear(taxYear, taxYear.startsOn().plusMonths(5)), plain.entered(),
                plain.assessee(), plain.family(), plain.ledgers(), plain.elections(), cgInput, plain.filing());
        assertThatThrownBy(() -> NodeHarness.with(disallowPrior).regime(plain.regime()).inputs(engineInputs)
                .run(new CapitalGainsNode()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(priorDay.toString())
                .hasMessageContaining(VALUED.toString());
    }

    @ParameterizedTest
    @CsvSource({"55, 4677.62, 822.38", "45, 4500, 0"})
    void compute_whenAnEquityOrientedFundHasANav_usesTheNavUpToTheSalePrice(double sell, String cost, String gain) {
        // Given — W-608 figures 1 and 2: 100 units bought 2016-05-02 at 40, NAV 46.7762 -> 4,677.62; sold 2025-07-01
        // at 55: max(4,000, min(4,677.62, 5,500)) = 4,677.62; at 45: max(4,000, min(4,677.62, 4,500)) = 4,500
        TradeOutcomeEntity sale = sale("one", 2025, 40, sell, 100, LocalDate.of(2016, 5, 2));
        sale.setAssetType(AssetType.MUTUAL_FUND);
        sale.setSellDate(LocalDate.of(2025, 7, 1));
        InstrumentValuation nav = new InstrumentValuation(INFY, VALUED, new BigDecimal("46.7762"), Basis.NAV,
                Optional.empty(), Optional.of(VALUED));
        InstrumentFundSharesService fundShares = mock(InstrumentFundSharesService.class);
        when(fundShares.sharesFor(eq(INFY), any())).thenReturn(Optional.of(new FundShares(9_650, 120, 0, 0, 0)));

        // When
        CapitalGainsHead head = (CapitalGainsHead) CapitalGainsHarness
                .run(2025, inputWith(2025, List.of(nav), List.of(sale), fundShares)).value();

        // Then
        assertThat(head.total()).isEqualTo(Money.of(gain));
        assertThat(head.bucketOutcomes()).singleElement()
                .satisfies(outcome -> assertThat(outcome.costOfAcquisition()).isEqualTo(Money.of(cost)));
    }

    private static InstrumentValuation exchangeQuote(String exchange, String high, LocalDate quotedOn) {
        return new InstrumentValuation(INFY, VALUED, new BigDecimal(high), Basis.QUOTED_HIGH,
                Optional.of(exchange), Optional.of(quotedOn));
    }

    private static RulePack packWithLastTradedBefore(TaxYearId taxYear, boolean lastTradedBefore) {
        RulePack shipped = new ClasspathRulePackProvider("rulepacks", Set.of(taxYear),
                new JsonPackAssembler(LockedInstruments.of(taxYear))).load(taxYear);
        RuleRow existing = shipped.rules().get(RuleIds.CG_COST_GRANDFATHER);
        List<RuleVersion> versions = existing.versions().stream().map(version -> {
            GrandfatheredCost def = (GrandfatheredCost) version.definition().orElseThrow();
            GrandfatheredCost updated = new GrandfatheredCost(def.valuedOn(), def.part(), def.indexedToYear(),
                    def.indexedFromDate(), def.indexedAcquisitions(), def.unlisted(), def.acrossExchanges(), lastTradedBefore);
            return new RuleVersion(version.validity(), version.regimes(), version.cap(), version.relief(),
                    version.rounding(), Optional.of(updated), version.conditions(), version.provision1961(),
                    version.provision2025(), version.introducedBy(), version.legalStatus(),
                    version.publicationStatus(), version.provenance());
        }).toList();
        Map<RuleId, RuleRow> rules = new HashMap<>(shipped.rules());
        rules.put(existing.id(), new RuleRow(existing.id(), existing.axis(), versions, existing.midYearCombination(),
                existing.midYearCombinationRule(), existing.prorationBasis(), existing.headProvenance()));
        return new RulePack(shipped.taxYear(), shipped.layers(), shipped.instruments(), rules, shipped.ruleSets(),
                shipped.components(), shipped.regimes(), shipped.disallowanceSets(), shipped.conditionSets(),
                shipped.funds(), shipped.declarations(), shipped.itrForms(), shipped.explanations(),
                shipped.certificates(), shipped.claims());
    }

    private static CapitalGainsHead compute(int year, Double registeredValue, List<TradeOutcomeEntity> sales) {
        return (CapitalGainsHead) CapitalGainsHarness.run(year, input(year, registeredValue, sales)).value();
    }

    private static CapitalGainsInput input(int year, Double registeredValue, List<TradeOutcomeEntity> sales) {
        List<InstrumentValuation> values = registeredValue == null ? List.of()
                : List.of(new InstrumentValuation(INFY, VALUED, BigDecimal.valueOf(registeredValue), Basis.QUOTED_HIGH, Optional.empty(), Optional.empty()));
        return inputWith(year, values, sales);
    }

    private static CapitalGainsInput inputWith(int year, List<InstrumentValuation> values, List<TradeOutcomeEntity> sales) {
        return inputWith(year, values, sales, mock(InstrumentFundSharesService.class));
    }

    private static CapitalGainsInput inputWith(int year, List<InstrumentValuation> values, List<TradeOutcomeEntity> sales,
                                               InstrumentFundSharesService fundShares) {
        TradeOutcomeRepository rows = mock(TradeOutcomeRepository.class);
        when(rows.findByEmailAndAccountHolderIdAndSellDateBetween(eq(EMAIL), any(), any(), any())).thenReturn(sales);
        InstrumentValuationService valuations = mock(InstrumentValuationService.class);
        if (!values.isEmpty()) {
            when(valuations.forStocks(Set.of(INFY))).thenReturn(Map.of(INFY, values));
        }
        CapitalGainsSummaryService summary = new CapitalGainsSummaryService(rows, fundShares,
                mock(InstrumentService.class), Clock.systemUTC(), valuations, mock(SecurityMovementRepository.class), mock(TransactionRepository.class));
        return new CapitalGainsAdapter(summary, mock(HeldTradeService.class), mock(InstrumentService.class), mock(TaxLaw.class))
                .inputFor(EMAIL, TradeHolders.PORTFOLIO_HOLDER, TaxYearId.of(year));
    }

    private static TradeOutcomeEntity sale(String id, int year, double buy, double sell, double units, LocalDate bought) {
        TradeOutcomeEntity row = new TradeOutcomeEntity();
        row.setId(id);
        row.setStockCode(INFY);
        row.setAssetType(AssetType.EQUITY);
        row.setAccountHolderId(TradeHolders.OWN_ID);
        row.setBuyDate(bought);
        row.setSellDate(LocalDate.of(year, 8, 1));
        row.setSellExchangeName("NSE");
        row.setAcquisitionMode(AcquisitionMode.PURCHASE);
        row.setBuyChargeBreakup(Map.of("STT", 0.1));
        row.setSellChargeBreakup(Map.of("STT", 0.1));
        row.setCorporateActionAdjustedBuyPrice(buy);
        row.setSellPrice(sell);
        row.setBuyQuantity(units);
        row.setSellQuantity(units);
        return row;
    }

    private static CorporateActionEntity action(CorporateActionType type, String ratio) {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setType(type);
        action.setExDate(VALUED.plusMonths(1));
        action.setRatio(ratio);
        return action;
    }
}
