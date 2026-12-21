package com.thiru.wealthlens.taxplanning.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.dto.InstrumentValuation.Basis;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BusinessTrustKind;
import com.thiru.wealthlens.portfolio.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.service.InstrumentBondFactsService;
import com.thiru.wealthlens.portfolio.service.InstrumentBusinessTrustService;
import com.thiru.wealthlens.portfolio.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.service.InstrumentValuationService;
import com.thiru.wealthlens.taxengine.input.CapitalGainsInput;
import com.thiru.wealthlens.taxengine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.taxengine.rules.definition.CapitalGainsPart;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxengine.rules.money.Money;
import com.thiru.wealthlens.taxengine.test.CapitalGainsHarness;
import com.thiru.wealthlens.testsupport.TradeHolders;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Hand-worked W-600 examples (D-1501): a registered REIT or InvIT unit (10 units) is published as {@code BUSINESS_TRUST},
 * takes the listed holding period (12 months), short-term and long-term listed parts with STT on transfer only, and 31-1-2018
 * grandfathering; an unregistered unit stays {@code EQUITY} and a sale without STT is refused.
 */
class BusinessTrustCapitalGainsTest {

    private static final String EMAIL = "reit-holder@example.com";
    private static final String STOCK = "EMBASSY";
    private static final LocalDate GRANDFATHER_DATE = LocalDate.of(2018, 1, 31);
    private static final CapitalGainsPart LONG_TERM_LISTED_EQUITY = new CapitalGainsPart("LONG_TERM_LISTED_EQUITY");
    private static final CapitalGainsPart SHORT_TERM_LISTED_EQUITY = new CapitalGainsPart("SHORT_TERM_LISTED_EQUITY");

    @Test
    void compute_whenRegisteredLongTermSoldIn2026WithTransferSttOnly_takesLongTermListedPartAndGain500() {
        // Given — 10 units bought 2024-05-10 at ₹300, sold on NSE 2026-08-10 at ₹350, STT on sale only → gain ₹500
        TradeOutcomeEntity sale = sale(300, 350, LocalDate.of(2024, 5, 10), LocalDate.of(2026, 8, 10), true);

        // When
        CapitalGainsHead head = compute(2026, Optional.of(BusinessTrustKind.REIT), null, sale);

        // Then
        assertThat(head.total()).isEqualTo(Money.of("500"));
        assertThat(head.parts()).containsEntry(LONG_TERM_LISTED_EQUITY, Money.of("500"));
    }

    @Test
    void compute_whenUnregisteredLongTermSoldWithTransferSttOnly_isRefusedAsEquity() {
        // Given — same trade, unregistered → stays EQUITY, refused for want of acquisition STT
        TradeOutcomeEntity sale = sale(300, 350, LocalDate.of(2024, 5, 10), LocalDate.of(2026, 8, 10), true);

        // When / Then
        assertThatThrownBy(() -> compute(2026, Optional.empty(), null, sale))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void compute_whenRegisteredShortTermSoldIn2026WithTransferSttOnly_takesShortTermListedPartAndGain500() {
        // Given — 10 units bought 2026-01-05 at ₹300, sold on NSE 2026-08-10 at ₹350, STT on sale only → gain ₹500
        TradeOutcomeEntity sale = sale(300, 350, LocalDate.of(2026, 1, 5), LocalDate.of(2026, 8, 10), true);

        // When
        CapitalGainsHead head = compute(2026, Optional.of(BusinessTrustKind.INVIT), null, sale);

        // Then
        assertThat(head.total()).isEqualTo(Money.of("500"));
        assertThat(head.parts()).containsEntry(SHORT_TERM_LISTED_EQUITY, Money.of("500"));
    }

    @Test
    void compute_whenRegisteredLongTermSoldIn2025WithTransferSttOnly_takesLongTermListedPartAndGain500() {
        // Given — TY 2025-26: 10 units bought 2024-05-10 at ₹300, sold on NSE 2025-08-11 at ₹350, STT on sale only → gain ₹500
        TradeOutcomeEntity sale = sale(300, 350, LocalDate.of(2024, 5, 10), LocalDate.of(2025, 8, 11), true);

        // When
        CapitalGainsHead head = compute(2025, Optional.of(BusinessTrustKind.REIT), null, sale);

        // Then
        assertThat(head.total()).isEqualTo(Money.of("500"));
        assertThat(head.parts()).containsEntry(LONG_TERM_LISTED_EQUITY, Money.of("500"));
    }

    @Test
    void compute_whenRegisteredBoughtBefore2018WithQuotedHigh320_grandfathersCostTo320AndGain300() {
        // Given — 10 units bought 2017-06-01 at ₹250, QUOTED_HIGH ₹320 on 2018-01-31, sold at ₹350 → cost ₹3200, gain ₹300
        TradeOutcomeEntity sale = sale(250, 350, LocalDate.of(2017, 6, 1), LocalDate.of(2026, 8, 10), true);
        InstrumentValuation valuation = new InstrumentValuation(
                STOCK, GRANDFATHER_DATE, new BigDecimal("320"), Basis.QUOTED_HIGH, Optional.empty(), Optional.empty());

        // When
        CapitalGainsHead head = compute(2026, Optional.of(BusinessTrustKind.REIT), valuation, sale);

        // Then
        assertThat(head.total()).isEqualTo(Money.of("300"));
        assertThat(head.parts()).containsEntry(LONG_TERM_LISTED_EQUITY, Money.of("300"));
        assertThat(head.bucketOutcomes()).singleElement()
                .satisfies(outcome -> assertThat(outcome.costOfAcquisition()).isEqualTo(Money.of("3200")));
    }

    @Test
    void compute_whenRegisteredSoldWithoutStt_isRefused() {
        // Given — sale without STT on transfer → matches no row and is refused
        TradeOutcomeEntity sale = sale(300, 350, LocalDate.of(2024, 5, 10), LocalDate.of(2026, 8, 10), false);

        // When / Then
        assertThatThrownBy(() -> compute(2026, Optional.of(BusinessTrustKind.REIT), null, sale))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static TradeOutcomeEntity sale(double buyPrice, double sellPrice, LocalDate boughtOn, LocalDate soldOn,
                                           boolean sellSttPaid) {
        TradeOutcomeEntity row = new TradeOutcomeEntity();
        row.setId("bt-1");
        row.setEmail(EMAIL);
        row.setStockCode(STOCK);
        row.setAssetType(AssetType.EQUITY);
        row.setBuyDate(boughtOn);
        row.setSellDate(soldOn);
        row.setCorporateActionAdjustedBuyPrice(buyPrice);
        row.setSellPrice(sellPrice);
        row.setBuyQuantity(10.0);
        row.setSellQuantity(10.0);
        row.setBuyChargeBreakup(Map.of("BROKERAGE", 0.0));
        row.setSellChargeBreakup(sellSttPaid ? Map.of("STT", 1.0) : Map.of("BROKERAGE", 0.0));
        row.setSellExchangeName("NSE");
        row.setSellSegment(TradeSegment.DELIVERY);
        row.setAccountHolderId(TradeHolders.OWN_ID);
        return row;
    }

    private static CapitalGainsHead compute(int year, Optional<BusinessTrustKind> trustKind, InstrumentValuation valuation,
                                            TradeOutcomeEntity sale) {
        TradeOutcomeRepository rows = mock(TradeOutcomeRepository.class);
        when(rows.findByEmailAndSellDateBetween(eq(EMAIL), any(), any())).thenReturn(List.of(sale));
        InstrumentBusinessTrustService trusts = mock(InstrumentBusinessTrustService.class);
        when(trusts.kindFor(STOCK)).thenReturn(trustKind);
        InstrumentValuationService valuations = mock(InstrumentValuationService.class);
        when(valuations.forStocks(Set.of(STOCK)))
                .thenReturn(valuation == null ? Map.of() : Map.of(STOCK, List.of(valuation)));
        CapitalGainsSummaryService summary = new CapitalGainsSummaryService(rows, mock(InstrumentFundSharesService.class),
                mock(InstrumentBondFactsService.class), trusts, Clock.systemUTC(), valuations, mock(SecurityMovementRepository.class), mock(TransactionRepository.class));
        CapitalGainsInput input = new CapitalGainsAdapter(summary, mock(HeldTradeService.class))
                .inputFor(EMAIL, TradeHolders.PORTFOLIO_HOLDER, TaxYearId.of(year));
        return (CapitalGainsHead) CapitalGainsHarness.run(year, input).value();
    }
}
