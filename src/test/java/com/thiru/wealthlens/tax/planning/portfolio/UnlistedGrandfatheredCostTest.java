package com.thiru.wealthlens.tax.planning.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.PreviousOwnerAcquisition;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentValuation.Basis;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentValuationService;
import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.trade.dto.ShareEvidence;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.pipeline.CapitalGainsHead;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.engine.test.CapitalGainsHarness;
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
 * then the cost floor and proceeds cap. Earlier acquisitions require an explicit cost choice.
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
    void compute_whenAnUnlistedLotWasLaterDemerged_refusesIndexingAndNamesTheAction() {
        // Given
        TradeOutcomeEntity sale = sale(100, 150, LocalDate.of(2015, 6, 10), LocalDate.of(2026, 8, 10));
        CorporateActionEntity action = new CorporateActionEntity();
        action.setType(CorporateActionType.DEMERGER);
        action.setExDate(VALUED.plusMonths(1));
        sale.setAppliedCorporateActions(List.of(action));

        // When / Then
        assertThatThrownBy(() -> compute(2026, NOT_LISTED, sale))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(STOCK).hasMessageContaining("DEMERGER").hasMessageContaining("W-601b");
    }

    @Test
    void compute_whenAnUnlistedLotWasLaterSplit_keepsTheIndexedCost() {
        // Given
        TradeOutcomeEntity sale = sale(100, 150, LocalDate.of(2015, 6, 10), LocalDate.of(2026, 8, 10));
        CorporateActionEntity action = new CorporateActionEntity();
        action.setType(CorporateActionType.STOCK_SPLIT);
        action.setExDate(VALUED.plusMonths(1));
        sale.setAppliedCorporateActions(List.of(action));

        // When
        CapitalGainsHead head = compute(2026, NOT_LISTED, sale);

        // Then — the adjusted cost already reflects the split, 150 − 100 × 272 / 254.
        assertThat(head.total()).isEqualTo(Money.of("42.91"));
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

    @ParameterizedTest
    @CsvSource({"2025, 2025-08-11", "2026, 2026-08-10"})
    void compute_whenTheSellerDocumentsAnIpoOffer_indexesTheUnlistedShare(int year, LocalDate sold) {
        // Given — the exchange on which the share later listed was not the sale venue.
        TradeOutcomeEntity row = sale(100, 150, LocalDate.of(2015, 6, 10), sold);
        row.setSellExchangeName(null);
        ShareEvidence evidence = new ShareEvidence(new ShareEvidence.Offer(sold, sold.plusDays(1), "NSE", sold,
                new BigDecimal("150")), null);

        // When
        CapitalGainsHead result = compute(year, NOT_LISTED, row, evidence);

        // Then — 150 − 100 × 272 / 254.
        assertThat(result.total()).isEqualTo(Money.of("42.91"));
        assertThatThrownBy(() -> compute(year, NOT_LISTED, row, new ShareEvidence(new ShareEvidence.Offer(
                sold, sold.plusDays(1), "NSE", sold, new BigDecimal("151")), null))).hasMessageContaining("exceed");
        row.setSellChargeBreakup(Map.of());
        assertThatThrownBy(() -> compute(year, NOT_LISTED, row, evidence)).hasMessageContaining("seller STT");
    }

    @Test
    void compute_whenOfferEvidenceIsIncompleteOrForAnIpoBuyer_refusesTheSellerRoute() {
        // Given
        LocalDate sold = LocalDate.of(2026, 8, 10);
        TradeOutcomeEntity row = sale(100, 150, LocalDate.of(2015, 6, 10), sold);
        row.setAcquisitionMode(AcquisitionMode.IPO);
        BigDecimal price = new BigDecimal("145");
        ShareEvidence offer = new ShareEvidence(new ShareEvidence.Offer(sold, sold.plusDays(1), "NSE", sold, price), null);

        // When / Then
        assertThatThrownBy(() -> compute(2026, NOT_LISTED, row, offer)).hasMessageContaining("direct acquisition");
        assertThatThrownBy(() -> new ShareEvidence.Offer(sold, null, "NSE", sold, price)).hasMessageContaining("later listing");
        assertThatThrownBy(() -> new ShareEvidence.Offer(sold, sold, "NSE", sold, price)).hasMessageContaining("later listing");
        assertThatThrownBy(() -> new ShareEvidence.Offer(sold, sold.plusDays(1), "NSE", sold.minusDays(1), price))
                .hasMessageContaining("transfer-day valuation");
    }

    @ParameterizedTest
    @CsvSource({"GIFT", "WILL", "INHERITANCE"})
    void compute_whenBothOwnersAcquiredInTheSameYear_usesTheRecordedPredecessorCost(AcquisitionMode mode) {
        // Given
        LocalDate acquired = LocalDate.of(2015, 6, 10);
        TradeOutcomeEntity row = sale(100, 150, acquired, LocalDate.of(2026, 8, 10));
        row.setAcquisitionMode(mode);
        row.setPreviousOwnerAcquisition(PreviousOwnerAcquisition.ON_EXCHANGE);
        row.setBuyChargeBreakup(Map.of());

        // When
        CapitalGainsHead result = compute(2026, NOT_LISTED, row, actual(acquired, acquired.plusMonths(1)));

        // Then — 150 − 100 × 272 / 254.
        assertThat(result.total()).isEqualTo(Money.of("42.91"));
        assertThatThrownBy(() -> compute(2026, NOT_LISTED, row, actual(acquired, acquired.plusYears(1))))
                .hasMessageContaining("unambiguous");
        assertThatThrownBy(() -> compute(2026, NOT_LISTED, row, actual(acquired, VALUED.plusDays(1))))
                .hasMessageContaining("unambiguous");
    }

    @ParameterizedTest
    @CsvSource({"2025, 2025-08-11", "2026, 2026-08-10"})
    void compute_whenAnEarlierPurchaseHasAnElection_appliesTheFloorToTheChosenAmount(int year, LocalDate sold) {
        // Given
        LocalDate base = LocalDate.of(2001, 4, 1);
        LocalDate acquired = base.minusDays(1);
        TradeOutcomeEntity row = sale(100, 500, acquired, sold);
        ShareEvidence elected = new ShareEvidence(null, new ShareEvidence.AcquisitionHistory(acquired, null, null,
                ShareEvidence.Choice.FAIR_MARKET_VALUE, base, new BigDecimal("150")));

        // When
        CapitalGainsHead original = compute(year, NOT_LISTED, row, actual(acquired, null));
        CapitalGainsHead chosen = compute(year, NOT_LISTED, row, elected);

        // Then — 500 − 100 × 272 / 100 and 500 − 150 × 272 / 100.
        assertThat(original.total()).isEqualTo(Money.of("228"));
        assertThat(chosen.total()).isEqualTo(Money.of("92"));
        assertThat(compute(year, NOT_LISTED, sale(100, 500, base, sold)).total()).isEqualTo(Money.of("228"));
        assertThatThrownBy(() -> compute(year, NOT_LISTED, row, new ShareEvidence(null, new ShareEvidence.AcquisitionHistory(
                acquired, null, null, ShareEvidence.Choice.FAIR_MARKET_VALUE, acquired, new BigDecimal("150")))))
                .hasMessageContaining("cannot use");
    }

    private static ShareEvidence actual(LocalDate acquired, LocalDate received) {
        return new ShareEvidence(null, new ShareEvidence.AcquisitionHistory(acquired, received, received == null ? null : false,
                ShareEvidence.Choice.ACTUAL_COST, null, null));
    }

    private static CapitalGainsHead compute(int year, InstrumentValuation valuation, TradeOutcomeEntity sale,
                                             ShareEvidence... evidence) {
        TradeOutcomeRepository rows = mock(TradeOutcomeRepository.class);
        when(rows.findByEmailAndAccountHolderIdAndSellDateBetween(eq(EMAIL), any(), any(), any())).thenReturn(List.of(sale));
        if (evidence.length > 0) {
            sale.setSourceBuyEntryId("buy");
            sale.setSourceSellTransactionId("sell");
            List<TradeOutcomeRepository.RecordedEvidence> statements = java.util.Arrays.stream(evidence).map(fact -> {
                TradeOutcomeRepository.RecordedEvidence stored = mock(TradeOutcomeRepository.RecordedEvidence.class);
                when(stored.getEntryId()).thenReturn(fact.offer() == null ? "buy" : "sell");
                when(stored.getBody()).thenReturn(TJsonMapper.writeValueAsString(fact));
                return stored;
            }).toList();
            when(rows.shareEvidence(EMAIL, TradeHolders.PORTFOLIO_HOLDER.accountHolderId())).thenReturn(statements);
        }
        InstrumentValuationService valuations = mock(InstrumentValuationService.class);
        when(valuations.forStocks(Set.of(STOCK))).thenReturn(Map.of(STOCK, List.of(valuation)));
        CapitalGainsSummaryService summary = new CapitalGainsSummaryService(rows, mock(InstrumentFundSharesService.class),
                mock(InstrumentService.class), Clock.systemUTC(), valuations, mock(SecurityMovementRepository.class), mock(TransactionRepository.class));
        CapitalGainsInput input = new CapitalGainsAdapter(summary, mock(HeldTradeService.class), mock(InstrumentService.class), mock(TaxLaw.class))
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
