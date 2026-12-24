package com.thiru.wealthlens.taxplanning.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.dto.InstrumentValuation.Basis;
import com.thiru.wealthlens.portfolio.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.PreviousOwnerAcquisition;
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
import com.thiru.wealthlens.taxengine.input.CapitalGainsInput;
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

/**
 * Hand-worked W-599 examples (D-1494): a share not listed on 2018-01-31 gets cost × CII(2017-18) ÷ CII(acquisition FY),
 * then the existing floor and cap, for PURCHASE/ESOP acquired on or after 2001-04-01 with an exact date.
 */
class UnlistedGrandfatheredCostTest {

    private static final String EMAIL = "unlisted@example.com";
    private static final String STOCK = "UNLISTED";
    private static final LocalDate VALUED = LocalDate.of(2018, 1, 31);
    private static final InstrumentValuation NOT_LISTED =
            new InstrumentValuation(STOCK, VALUED, null, Basis.NOT_LISTED, java.util.Optional.empty(), java.util.Optional.empty());

    @ParameterizedTest
    @CsvSource({"2025, 2025-08-11", "2026, 2026-08-10"})
    void compute_whenNotListedPurchaseIn2015_indexesCostTo107Point09AndGain42Point91(int year, LocalDate soldOn) {
        // Given — FY 2015-16 (254) to 2017-18 (272): 100 * 272 / 254 = 107.09; gain = 150 - 107.09 = 42.91
        TradeOutcomeEntity sale = sale(100, 150, LocalDate.of(2015, 6, 10), soldOn);

        // When
        CapitalGainsHead head = compute(year, NOT_LISTED, sale);

        // Then
        assertThat(head.total()).isEqualTo(Money.of("42.91"));
        assertThat(head.bucketOutcomes()).singleElement()
                .satisfies(outcome -> assertThat(outcome.costOfAcquisition()).isEqualTo(Money.of("107.09")));
    }

    @Test
    void compute_whenNotListedPurchaseIn2016_indexesCostTo103Point03AndGain1Point97() {
        // Given — FY 2016-17 (264) to 2017-18 (272): 100 * 272 / 264 = 103.03; gain = 105 - 103.03 = 1.97
        TradeOutcomeEntity sale = sale(100, 105, LocalDate.of(2016, 7, 1), LocalDate.of(2026, 8, 10));

        // When
        CapitalGainsHead head = compute(2026, NOT_LISTED, sale);

        // Then
        assertThat(head.total()).isEqualTo(Money.of("1.97"));
    }

    @Test
    void compute_whenNotListedIndexedValueExceedsConsideration_capsCostAtConsideration() {
        // Given — indexed value 107.09 capped at sale 104 → cost 104, gain 0
        TradeOutcomeEntity sale = sale(100, 104, LocalDate.of(2015, 6, 10), LocalDate.of(2026, 8, 10));

        // When
        CapitalGainsHead head = compute(2026, NOT_LISTED, sale);

        // Then
        assertThat(head.total()).isEqualTo(Money.ZERO);
        assertThat(head.bucketOutcomes()).singleElement()
                .satisfies(outcome -> assertThat(outcome.costOfAcquisition()).isEqualTo(Money.of("104")));
    }

    @Test
    void compute_whenNotListedSaleIsBelowCost_keepsActualCostAsFloor() {
        // Given — sold at 90 below actual cost 100 → cost floor 100, loss −10
        TradeOutcomeEntity sale = sale(100, 90, LocalDate.of(2015, 6, 10), LocalDate.of(2026, 8, 10));

        // When
        CapitalGainsHead head = compute(2026, NOT_LISTED, sale);

        // Then
        assertThat(head.longTermLossLeft()).isEqualTo(Money.of("10"));
        assertThat(head.bucketOutcomes()).singleElement()
                .satisfies(outcome -> assertThat(outcome.gain()).isEqualTo(Money.of("-10")));
    }

    @Test
    void compute_whenNotListedEsopLotIn2015_indexesCostTo107Point09AndGain42Point91() {
        // Given — ESOP in TY 2026-27 (CG-PART-LONG-NOTIFIED covers ESOP), cost 100, sold 150 → gain 42.91
        TradeOutcomeEntity sale = sale(100, 150, LocalDate.of(2015, 6, 10), LocalDate.of(2026, 8, 10));
        sale.setAcquisitionMode(AcquisitionMode.ESOP);
        sale.setBuyChargeBreakup(Map.of());

        // When
        CapitalGainsHead head = compute(2026, NOT_LISTED, sale);

        // Then
        assertThat(head.total()).isEqualTo(Money.of("42.91"));
    }

    @Test
    void compute_whenNotListedLotWasAcquiredBefore2001_refusesNamingW599b() {
        // Given — acquired 2000-05-01 (pre-2001-04-01)
        TradeOutcomeEntity sale = sale(100, 150, LocalDate.of(2000, 5, 1), LocalDate.of(2026, 8, 10));

        // When / Then
        assertThatThrownBy(() -> compute(2026, NOT_LISTED, sale))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("W-599b")
                .hasMessageContaining("2001-04-01");
    }

    @Test
    void compute_whenNotListedLotHasBoundedAcquisitionDate_refusesNamingW599b() {
        // Given — ON_OR_BEFORE 2000-05-01 (clears pack threshold check so grandfathering's own exact-date guard fires)
        TradeOutcomeEntity sale = sale(100, 150, LocalDate.of(2000, 5, 1), LocalDate.of(2026, 8, 10));
        sale.setAcquisitionDateBound(AcquisitionDateBound.ON_OR_BEFORE);

        // When / Then
        assertThatThrownBy(() -> compute(2026, NOT_LISTED, sale))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("W-599b")
                .hasMessageContaining("ON_OR_BEFORE");
    }

    @Test
    void compute_whenNotListedLotWasAGift_refusesNamingW599b() {
        // Given — GIFT with ON_EXCHANGE (reaches LONG_TERM_LISTED_EQUITY in TY 2026-27)
        TradeOutcomeEntity sale = sale(100, 150, LocalDate.of(2015, 6, 10), LocalDate.of(2026, 8, 10));
        sale.setAcquisitionMode(AcquisitionMode.GIFT);
        sale.setPreviousOwnerAcquisition(PreviousOwnerAcquisition.ON_EXCHANGE);
        sale.setBuyChargeBreakup(Map.of());

        // When / Then
        assertThatThrownBy(() -> compute(2026, NOT_LISTED, sale))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("W-599b")
                .hasMessageContaining("GIFT");
    }

    @Test
    void compute_whenQuotedHighIsRegistered_usesQuotedValueUnchanged() {
        // Given — QUOTED_HIGH 120 on 2018-01-31, cost 100, sold 150 → gain 30
        TradeOutcomeEntity sale = sale(100, 150, LocalDate.of(2015, 6, 10), LocalDate.of(2026, 8, 10));
        InstrumentValuation quoted = new InstrumentValuation(
                STOCK, VALUED, new BigDecimal("120"), Basis.QUOTED_HIGH, java.util.Optional.empty(), java.util.Optional.empty());

        // When
        CapitalGainsHead head = compute(2026, quoted, sale);

        // Then
        assertThat(head.total()).isEqualTo(Money.of("30"));
    }

    private static CapitalGainsHead compute(int year, InstrumentValuation valuation, TradeOutcomeEntity sale) {
        TradeOutcomeRepository rows = mock(TradeOutcomeRepository.class);
        when(rows.findByEmailAndSellDateBetween(eq(EMAIL), any(), any())).thenReturn(List.of(sale));
        InstrumentValuationService valuations = mock(InstrumentValuationService.class);
        when(valuations.forStocks(Set.of(STOCK))).thenReturn(Map.of(STOCK, List.of(valuation)));
        CapitalGainsSummaryService summary = new CapitalGainsSummaryService(rows, mock(InstrumentFundSharesService.class),
                mock(InstrumentBondFactsService.class), mock(InstrumentBusinessTrustService.class), mock(InstrumentMaturityService.class), Clock.systemUTC(), valuations, mock(SecurityMovementRepository.class), mock(TransactionRepository.class));
        CapitalGainsInput input = new CapitalGainsAdapter(summary, mock(HeldTradeService.class))
                .inputFor(EMAIL, TradeHolders.PORTFOLIO_HOLDER, TaxYearId.of(year));
        return (CapitalGainsHead) CapitalGainsHarness.run(year, input).value();
    }

    private static TradeOutcomeEntity sale(double buy, double sell, LocalDate bought, LocalDate sold) {
        TradeOutcomeEntity row = new TradeOutcomeEntity();
        row.setId("sale-1");
        row.setStockCode(STOCK);
        row.setAssetType(AssetType.EQUITY);
        row.setAccountHolderId(TradeHolders.OWN_ID);
        row.setBuyDate(bought);
        row.setSellDate(sold);
        row.setSellExchangeName("NSE");
        row.setAcquisitionMode(AcquisitionMode.PURCHASE);
        row.setBuyChargeBreakup(Map.of("STT", 0.1));
        row.setSellChargeBreakup(Map.of("STT", 0.1));
        row.setCorporateActionAdjustedBuyPrice(buy);
        row.setSellPrice(sell);
        row.setBuyQuantity(1.0);
        row.setSellQuantity(1.0);
        return row;
    }
}
