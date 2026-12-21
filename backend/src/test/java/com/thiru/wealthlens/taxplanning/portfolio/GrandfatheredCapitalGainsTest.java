package com.thiru.wealthlens.taxplanning.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.dto.InstrumentValuation.Basis;
import com.thiru.wealthlens.portfolio.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.PreviousOwnerAcquisition;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.service.InstrumentBondFactsService;
import com.thiru.wealthlens.portfolio.service.InstrumentBusinessTrustService;
import com.thiru.wealthlens.portfolio.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.service.InstrumentValuationService;
import com.thiru.wealthlens.taxengine.input.CapitalGainsInput;
import com.thiru.wealthlens.taxengine.pipeline.BucketOutcome;
import com.thiru.wealthlens.taxengine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxengine.test.CapitalGainsHarness;
import com.thiru.wealthlens.testsupport.TradeHolders;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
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
        InstrumentValuation unlisted = new InstrumentValuation(INFY, VALUED, null, Basis.NOT_LISTED);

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
        InstrumentValuation unlisted = new InstrumentValuation(INFY, VALUED, null, Basis.NOT_LISTED);

        // When / Then
        assertThatThrownBy(() -> CapitalGainsHarness.run(2026, inputWith(2026, List.of(unlisted), List.of(sale))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("W-599b")
                .hasMessageContaining("GIFT");
    }

    @Test
    void compute_whenOnlyAnotherDatesValueIsOnFile_namesTheRequiredDate() {
        TradeOutcomeEntity sale = sale("one", 2025, 100, 200, 1, BOUGHT);
        InstrumentValuation other = new InstrumentValuation(INFY, VALUED.plusDays(1), new BigDecimal("150"), Basis.QUOTED_HIGH);

        assertThatThrownBy(() -> CapitalGainsHarness.run(2025, inputWith(2025, List.of(other), List.of(sale))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(VALUED.toString());
    }

    @Test
    void compute_whenTheRegisteredValueRoundsToNil_usesThePurchaseCost() {
        TradeOutcomeEntity sale = sale("one", 2025, 10, 20, 1, BOUGHT);

        assertThat(compute(2025, 0.001, List.of(sale)).total()).isEqualTo(Money.of("10"));
    }

    private static CapitalGainsHead compute(int year, Double registeredValue, List<TradeOutcomeEntity> sales) {
        return (CapitalGainsHead) CapitalGainsHarness.run(year, input(year, registeredValue, sales)).value();
    }

    private static CapitalGainsInput input(int year, Double registeredValue, List<TradeOutcomeEntity> sales) {
        List<InstrumentValuation> values = registeredValue == null ? List.of()
                : List.of(new InstrumentValuation(INFY, VALUED, BigDecimal.valueOf(registeredValue), Basis.QUOTED_HIGH));
        return inputWith(year, values, sales);
    }

    private static CapitalGainsInput inputWith(int year, List<InstrumentValuation> values, List<TradeOutcomeEntity> sales) {
        TradeOutcomeRepository rows = mock(TradeOutcomeRepository.class);
        when(rows.findByEmailAndSellDateBetween(eq(EMAIL), any(), any())).thenReturn(sales);
        InstrumentValuationService valuations = mock(InstrumentValuationService.class);
        if (!values.isEmpty()) {
            when(valuations.forStocks(Set.of(INFY))).thenReturn(Map.of(INFY, values));
        }
        CapitalGainsSummaryService summary = new CapitalGainsSummaryService(rows, mock(InstrumentFundSharesService.class),
                mock(InstrumentBondFactsService.class), mock(InstrumentBusinessTrustService.class), Clock.systemUTC(), valuations);
        return new CapitalGainsAdapter(summary, mock(HeldTradeService.class))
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
