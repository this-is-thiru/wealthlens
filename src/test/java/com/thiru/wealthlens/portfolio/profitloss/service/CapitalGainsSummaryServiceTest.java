package com.thiru.wealthlens.portfolio.profitloss.service;

import static com.thiru.wealthlens.testsupport.MoneyAssert.assertCanonical;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.holding.dto.Acquisition;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.BondFacts;
import com.thiru.wealthlens.portfolio.instrument.dto.FundShares;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentValuationService;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsBucket;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsGift;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsSales;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsSummary;
import com.thiru.wealthlens.portfolio.profitloss.dto.SoldStock;
import com.thiru.wealthlens.portfolio.profitloss.dto.enums.SttEvidence;
import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.trade.dto.TradeVenue;
import com.thiru.wealthlens.portfolio.trade.dto.enums.MissingSaleFact;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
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
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * The published capital-gains read-model, from hand-worked rows (D-238): each bucket's sale value, adjusted cost and
 * charges by code, summed over its rows; the gain is the engine's to net (W-162a).
 */
@ExtendWith(MockitoExtension.class)
class CapitalGainsSummaryServiceTest {

    private static final String EMAIL = "user@example.com";
    private static final String YEAR = "2025-2026";
    private static final LocalDate A_AND_B_BOUGHT_ON = LocalDate.of(2025, 1, 2);

    @Mock
    private TradeOutcomeRepository tradeOutcomeRepository;

    @Mock
    private InstrumentFundSharesService instrumentFundSharesService;

    @Mock
    private InstrumentService instrumentService;

    @Mock
    private InstrumentValuationService instrumentValuationService;

    @Mock
    private SecurityMovementRepository securityMovementRepository;

    @Mock
    private TransactionRepository transactionRepository;

    /** A fixed clock, so a stamped time is the one the test chose (W-382d). */
    @Spy
    private Clock clock = Clock.fixed(Instant.parse("2026-11-30T04:30:00Z"), ZoneOffset.UTC);

    @InjectMocks
    private CapitalGainsSummaryService service;

    /** A disposal, with no charges until {@link #charged} gives it some. */
    private static TradeOutcomeEntity row(String id, AssetType assetType, double sellPrice, double buyPrice,
            double quantity) {
        TradeOutcomeEntity row = new TradeOutcomeEntity();
        row.setId(id);
        row.setStockCode("STOCK-" + id);
        row.setAssetType(assetType);
        row.setSellDate(LocalDate.of(2025, 6, 2));
        row.setBuyDate(LocalDate.of(2024, 1, 2));
        row.setSellPrice(sellPrice);
        row.setSellQuantity(quantity);
        row.setCorporateActionAdjustedBuyPrice(buyPrice);
        row.setBuyQuantity(quantity);
        row.setAccountHolderId(TradeHolders.OWN_ID);
        return row;
    }

    /** The row with brokerage on each side, broken down by code. */
    private static TradeOutcomeEntity charged(TradeOutcomeEntity row, double buyBrokerage, double sellBrokerage) {
        row.setBuyBrokerCharges(buyBrokerage);
        row.setBuyChargeBreakup(Map.of("BROKERAGE", buyBrokerage));
        row.setSellBrokerCharges(sellBrokerage);
        row.setSellChargeBreakup(Map.of("BROKERAGE", sellBrokerage));
        return row;
    }

    /** The row's sale bore STT and its buy none, the case S.O. 5054(E) decides. */
    private static TradeOutcomeEntity soldWithStt(TradeOutcomeEntity row) {
        row.setSellBrokerCharges(0.10);
        row.setSellChargeBreakup(Map.of("STT", 0.10));
        return row;
    }

    /** Rows A, B (equity bought 2025-01-02) and C (equity bought 2024-01-02) of the plan's table, each sale bearing STT. */
    private static List<TradeOutcomeEntity> rowsAtoC() {
        TradeOutcomeEntity a = charged(row("A", AssetType.EQUITY, 120, 100, 10), 5, 7);
        a.setSellChargeBreakup(Map.of("BROKERAGE", 7.0, "STT", 1.20));
        a.setSellBrokerCharges(8.20);
        a.setNetProfit(178.80);
        a.setBuyDate(A_AND_B_BOUGHT_ON);
        TradeOutcomeEntity b = charged(row("B", AssetType.EQUITY, 150, 130, 4), 2, 3);
        b.setSellMiscCharges(10);
        b.setSellChargeBreakup(Map.of("BROKERAGE", 3.0, "STT", 0.60));
        b.setBuyDate(A_AND_B_BOUGHT_ON);
        TradeOutcomeEntity c = charged(row("C", AssetType.EQUITY, 500, 300, 2), 4, 6);
        c.setSellChargeBreakup(Map.of("BROKERAGE", 6.0, "STT", 1.00));
        return List.of(a, b, c);
    }

    /**
     * W-485, W-502a, W-505b: rows A (Ravi's), B (Asha's), C (Asha's) and D (Ravi's, once entered as OUTSOURCED, 1 × 200): Ravi's
     * selection takes A and D, 10 × 120 + 1 × 200 = 1,400 fetched; Asha's takes B and C, 4 × 150 + 2 × 500 = 1,600.
     */
    @Test
    void summaryFor_whenTradesAreForSeveralHolders_takesEveryTradeOfTheSelectedHolder() {
        // Given
        List<TradeOutcomeEntity> rows = rowsAtoC();
        TradeOutcomeEntity d = row("D", AssetType.EQUITY, 200, 100, 1);
        when(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndSellDateBetween(eq(EMAIL), eq("ravi"), any(), any()))
                .thenReturn(List.of(rows.get(0), d));
        when(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndSellDateBetween(eq(EMAIL), eq("asha"), any(), any()))
                .thenReturn(rows.subList(1, 3));

        // When
        CapitalGainsSummary ravis = service.summaryFor(EMAIL, YEAR, new TradeHolder("ravi"));
        CapitalGainsSummary ashas = service.summaryFor(EMAIL, YEAR, new TradeHolder("asha"));

        // Then
        assertCanonical(1400, ravis.buckets().stream().mapToDouble(bucket -> bucket.amounts().considerationRupees()).sum());
        assertCanonical(1600, ashas.buckets().stream().mapToDouble(bucket -> bucket.amounts().considerationRupees()).sum());
    }

    /** W-762: A and B share every fact the law asks about, so a tax takes them as one bucket; shown, each is its own. */
    @Test
    void salesFor_whenTwoSalesShareABucket_keepsThemApartByName() {
        // Given
        when(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndSellDateBetween(eq(EMAIL), any(), any(), any())).thenReturn(rowsAtoC());

        // When
        CapitalGainsSales sales = service.salesFor(EMAIL, YEAR, TradeHolders.PORTFOLIO_HOLDER);

        // Then — 10 × 120, 4 × 150 and 2 × 500
        assertThat(service.summaryFor(EMAIL, YEAR, TradeHolders.PORTFOLIO_HOLDER).buckets()).hasSize(2);
        assertThat(sales.sold()).extracting(SoldStock::stockCode).containsExactly("STOCK-A", "STOCK-B", "STOCK-C");
        List<CapitalGainsBucket> buckets = sales.summary().buckets();
        assertCanonical(1200, buckets.get(0).amounts().considerationRupees());
        assertCanonical(600, buckets.get(1).amounts().considerationRupees());
        assertCanonical(1000, buckets.get(2).amounts().considerationRupees());
    }

    @Test
    void summaryFor_whenAnUnlistedShareLaterMerged_marksOnlyTheEarlierObservationUnavailable() {
        // Given
        TradeOutcomeEntity sale = row("A", AssetType.EQUITY, 120, 100, 1);
        LocalDate before = sale.getBuyDate();
        LocalDate onMerger = before.plusMonths(1);
        CorporateActionEntity merger = new CorporateActionEntity();
        merger.setType(CorporateActionType.MERGER);
        merger.setExDate(onMerger);
        sale.setAppliedCorporateActions(List.of(merger));
        String stock = sale.getStockCode();
        when(instrumentValuationService.forStocks(Set.of(stock))).thenReturn(Map.of(stock, List.of(
                new InstrumentValuation(stock, before, null, InstrumentValuation.Basis.NOT_LISTED, Optional.empty(), Optional.empty()),
                new InstrumentValuation(stock, onMerger, null, InstrumentValuation.Basis.NOT_LISTED, Optional.empty(), Optional.empty()))));

        // When
        var values = summaryOf(List.of(sale)).valuationsByBucket().get(0);

        // Then
        assertThat(values.notListedOn()).containsExactly(onMerger);
        assertThat(values.unavailable()).containsOnlyKeys(before);
        assertThat(values.unavailable().get(before)).contains("MERGER", onMerger.toString(), "W-601b");
    }

    private CapitalGainsSummary summaryOf(List<TradeOutcomeEntity> rows) {
        when(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndSellDateBetween(eq(EMAIL), any(), any(), any())).thenReturn(rows);
        return service.summaryFor(EMAIL, YEAR, TradeHolders.PORTFOLIO_HOLDER);
    }

    private static CapitalGainsBucket bucket(CapitalGainsSummary summary, LocalDate acquiredOn) {
        return summary.buckets().stream().filter(b -> b.acquiredOn().equals(acquiredOn)).findFirst().orElseThrow();
    }

    /** The bucket's sale value and cost. */
    private static void assertFetchedAndCost(CapitalGainsBucket bucket, double considerationRupees, double costRupees) {
        assertCanonical(considerationRupees, bucket.amounts().considerationRupees());
        assertCanonical(costRupees, bucket.amounts().costRupees());
    }

    @Test
    void summaryFor_whenDisposalActionsDiffer_separatesBucketsAndChangesReference() {
        // Given
        TradeOutcomeEntity ordinary = row("A", AssetType.EQUITY, 120, 100, 1);
        TradeOutcomeEntity buyback = row("B", AssetType.EQUITY, 120, 100, 1);
        String before = summaryOf(List.of(ordinary, buyback)).portfolioComputationRef();
        buyback.setDisposalCorporateAction(CorporateActionType.BUYBACK);

        // When
        CapitalGainsSummary summary = summaryOf(List.of(ordinary, buyback));

        // Then
        assertThat(summary.buckets()).hasSize(2);
        assertThat(summary.buckets()).extracting(CapitalGainsBucket::disposalCorporateAction)
                .containsExactlyInAnyOrder(Optional.empty(),
                        Optional.of(CorporateActionType.BUYBACK));
        assertThat(summary.portfolioComputationRef()).isNotEqualTo(before);
    }

    @Test
    void summaryFor_whenRowsShareTheirFacts_sumsTheirAmounts() {
        // When
        CapitalGainsSummary summary = summaryOf(rowsAtoC());

        // Then — A + B: 1,200 + 600 = 1,800 fetched, 1,000 + 520 = 1,520 cost; buy brokerage 5 + 2 = 7; sale brokerage
        // 7 + 3 = 10, STT 1.20 + 0.60 = 1.80, misc 10 (B's). C: 1,000 fetched, 600 cost; brokerage 4 and 6, STT 1.00
        assertThat(summary.buckets()).hasSize(2);
        CapitalGainsBucket ab = bucket(summary, A_AND_B_BOUGHT_ON);
        assertFetchedAndCost(ab, 1800.00, 1520.00);
        assertCanonical(7.00, ab.amounts().acquisition().rupeesByCode().get("BROKERAGE"));
        assertCanonical(10.00, ab.amounts().transfer().rupeesByCode().get("BROKERAGE"));
        assertCanonical(1.80, ab.amounts().transfer().rupeesByCode().get("STT"));
        assertCanonical(10.00, ab.amounts().transfer().miscRupees());
        CapitalGainsBucket c = bucket(summary, LocalDate.of(2024, 1, 2));
        assertFetchedAndCost(c, 1000.00, 600.00);
        assertCanonical(4.00, c.amounts().acquisition().rupeesByCode().get("BROKERAGE"));
        assertCanonical(6.00, c.amounts().transfer().rupeesByCode().get("BROKERAGE"));
        assertCanonical(1.00, c.amounts().transfer().rupeesByCode().get("STT"));
        assertThat(ab.assetType()).isEqualTo(AssetType.EQUITY);
    }

    @Test
    void summaryFor_whenARowPaidStt_publishesItAsACharge() {
        // When — row A's STT 1.20 is in its breakdown; whether it reduces the gain is the engine's (W-162a)
        CapitalGainsSummary summary = summaryOf(List.of(rowsAtoC().getFirst()));

        // Then — published as recorded, beside the brokerage, and not netted against anything
        CapitalGainsBucket a = summary.buckets().getFirst();
        assertFetchedAndCost(a, 1200.00, 1000.00);
        assertThat(a.amounts().transfer().rupeesByCode()).containsOnlyKeys("BROKERAGE", "STT");
        assertCanonical(1.20, a.amounts().transfer().rupeesByCode().get("STT"));
    }

    @Test
    void summaryFor_whenRowsCarrySubPaisaAmounts_takesEachRowToThePaisaBeforeSumming() {
        // Given — two sales of a fund at NAV 12.3456, bought at 10.1111, 10.123 units each (W-162a C1a)
        TradeOutcomeEntity first = row("P", AssetType.MUTUAL_FUND, 12.3456, 10.1111, 10.123);
        TradeOutcomeEntity second = row("Q", AssetType.MUTUAL_FUND, 12.3456, 10.1111, 10.123);
        when(instrumentFundSharesService.sharesFor(anyString(), any())).thenReturn(Optional.of(new FundShares(9_650, 120, 0, 0, 0)));

        // When
        CapitalGainsBucket fund = summaryOf(List.of(first, second)).buckets().getFirst();

        // Then — 12.3456 × 10.123 = 124.9745088 → 124.97 per row, so 249.94 (summed first it would be 249.95);
        // 10.1111 × 10.123 = 102.3546653 → 102.35 per row, so 204.70 (summed first, 204.71)
        assertFetchedAndCost(fund, 249.94, 204.70);
    }

    @Test
    void summaryFor_whenTheBreakdownsShowStt_recordsItOnEachSide() {
        // Given — row A's sale bore STT 1.20, its buy only brokerage; row D's buy and sale both bore STT
        TradeOutcomeEntity d = charged(row("D", AssetType.EQUITY, 110, 100, 1), 0, 0);
        d.setBuyChargeBreakup(Map.of("STT", 0.10));
        d.setBuyBrokerCharges(0.10);
        d.setSellChargeBreakup(Map.of("STT", 0.11));
        d.setSellBrokerCharges(0.11);

        // When
        CapitalGainsSummary summary = summaryOf(List.of(rowsAtoC().getFirst(), d));

        // Then — two short-term equity buckets, apart by STT on the buy (D-241); A's buy breakdown holds only
        // brokerage, so it records none (D-292)
        assertThat(summary.buckets()).hasSize(2);
        assertThat(summary.buckets().get(0).sttOnAcquisition()).isEqualTo(SttEvidence.NOT_PAID);
        assertThat(summary.buckets().get(0).sttOnTransfer()).isEqualTo(SttEvidence.PAID);
        assertThat(summary.buckets().get(1).sttOnAcquisition()).isEqualTo(SttEvidence.PAID);
        assertThat(summary.buckets().get(1).sttOnTransfer()).isEqualTo(SttEvidence.PAID);
    }

    @Test
    void summaryFor_whenNeitherSideHasABreakdown_recordsSttAsUnknownOnBoth() {
        // Given — a V1 sell with nil charges: nothing on record either side, which F1 read as no STT
        TradeOutcomeEntity v1 = row("V", AssetType.EQUITY, 120, 100, 1);

        // When
        CapitalGainsBucket only = summaryOf(List.of(v1)).buckets().getFirst();

        // Then — unknown, never NOT_PAID (D-292)
        assertThat(only.sttOnAcquisition()).isEqualTo(SttEvidence.UNKNOWN);
        assertThat(only.sttOnTransfer()).isEqualTo(SttEvidence.UNKNOWN);
    }

    @Test
    void summaryFor_whenTheSttLineIsNil_recordsItAsLeviedNil() {
        // Given — a sale of ₹120 bears 0.1% = ₹0.12, which rounds to ₹0 (D-1633)
        TradeOutcomeEntity small = row("N", AssetType.EQUITY, 120, 100, 1);
        small.setSellChargeBreakup(Map.of("BROKERAGE", 0.0, "STT", 0.0));

        // When
        CapitalGainsBucket only = summaryOf(List.of(small)).buckets().getFirst();

        // Then
        assertThat(only.sttOnTransfer()).isEqualTo(SttEvidence.LEVIED_NIL);
    }

    @Test
    void summaryFor_whenAFundUnitsBreakdownHasNoSttLine_recordsItAsUnknown() {
        // Given — the fund card skips the line when the scheme has no charge profile (D-1633)
        TradeOutcomeEntity unit = row("F", AssetType.MUTUAL_FUND, 120, 100, 1);
        unit.setSellChargeBreakup(Map.of("BROKERAGE", 0.0));
        when(instrumentFundSharesService.sharesFor(anyString(), any())).thenReturn(Optional.of(new FundShares(9_650, 120, 0, 0, 0)));

        // When
        CapitalGainsBucket only = summaryOf(List.of(unit)).buckets().getFirst();

        // Then
        assertThat(only.sttOnTransfer()).isEqualTo(SttEvidence.UNKNOWN);
    }

    @Test
    void summaryFor_whenAnExchangeTradedFundsBreakdownsHaveNoSttLine_recordsBothSidesAsUnknown() {
        // Given — W-651: its purchase bears no tax, and its sale has no line where its holdings shares were not on file
        TradeOutcomeEntity unit = row("F", AssetType.EQUITY, 120, 100, 1);
        unit.setBuyChargeBreakup(Map.of("BROKERAGE", 0.0));
        unit.setSellChargeBreakup(Map.of("BROKERAGE", 0.0));
        when(instrumentService.kindsOf(Set.of("STOCK-F"))).thenReturn(Map.of("STOCK-F", InstrumentKind.EXCHANGE_TRADED_FUND));
        when(instrumentFundSharesService.sharesFor(anyString(), any())).thenReturn(Optional.of(new FundShares(9_990, 10, 0, 0, 0)));

        // When
        CapitalGainsBucket only = summaryOf(List.of(unit)).buckets().getFirst();

        // Then
        assertThat(only.sttOnAcquisition()).isEqualTo(SttEvidence.UNKNOWN);
        assertThat(only.sttOnTransfer()).isEqualTo(SttEvidence.UNKNOWN);
    }

    @Test
    void summaryFor_whenOnlyTheBuyHasNoBreakdown_recordsEachSideAsItStands() {
        // Given — the buy predates the charge engine; the sale's breakdown levied STT
        TradeOutcomeEntity row = soldWithStt(row("W", AssetType.EQUITY, 120, 100, 1));

        // When
        CapitalGainsBucket only = summaryOf(List.of(row)).buckets().getFirst();

        // Then
        assertThat(only.sttOnAcquisition()).isEqualTo(SttEvidence.UNKNOWN);
        assertThat(only.sttOnTransfer()).isEqualTo(SttEvidence.PAID);
    }

    @Test
    void summaryFor_whenRowsDifferOnlyInWhetherTheBuysSttIsKnown_publishesThemApart() {
        // Given — one key but for the buy's evidence: PAID on X, nothing on record on Y
        TradeOutcomeEntity known = soldWithStt(row("X", AssetType.EQUITY, 110, 100, 1));
        known.setBuyChargeBreakup(Map.of("STT", 0.10));
        known.setBuyBrokerCharges(0.10);
        TradeOutcomeEntity unknown = soldWithStt(row("Y", AssetType.EQUITY, 130, 100, 1));

        // When
        CapitalGainsSummary summary = summaryOf(List.of(known, unknown));

        // Then — two buckets: 110 fetched for 100, and 130 for 100, by hand
        assertThat(summary.buckets()).extracting(CapitalGainsBucket::sttOnAcquisition)
                .containsExactly(SttEvidence.PAID, SttEvidence.UNKNOWN);
        assertFetchedAndCost(summary.buckets().get(0), 110.00, 100.00);
        assertFetchedAndCost(summary.buckets().get(1), 130.00, 100.00);
    }

    @Test
    void summaryFor_whenRowsDifferInHowOrWhenAcquired_publishesTheFactsApart() {
        // Given -- long-term equity sold with STT, no STT on any buy: a bonus, a row from before the acquisition was
        // kept, and two purchases a day apart. Facts only: no date means anything here (D-249)
        TradeOutcomeEntity bonus = soldWithStt(row("E", AssetType.EQUITY, 110, 0, 1));
        bonus.setAcquisitionMode(AcquisitionMode.CORPORATE_ACTION);
        bonus.setAcquisitionCorporateAction(CorporateActionType.BONUS);
        TradeOutcomeEntity unrecorded = soldWithStt(row("F", AssetType.EQUITY, 120, 100, 1));
        TradeOutcomeEntity first = soldWithStt(row("G", AssetType.EQUITY, 130, 100, 1));
        first.setAcquisitionMode(AcquisitionMode.PURCHASE);
        first.setBuyDate(LocalDate.of(2004, 9, 30));
        TradeOutcomeEntity next = soldWithStt(row("H", AssetType.EQUITY, 140, 100, 1));
        next.setAcquisitionMode(AcquisitionMode.PURCHASE);
        next.setBuyDate(LocalDate.of(2004, 10, 1));

        // When
        CapitalGainsSummary summary = summaryOf(List.of(bonus, unrecorded, first, next));

        // Then -- four buckets; 110 for 0, 120, 130 and 140 for 100 each, by hand
        assertThat(summary.buckets()).extracting(CapitalGainsBucket::acquisition, CapitalGainsBucket::acquiredOn)
                .containsExactly(tuple(Acquisition.of(CorporateActionType.BONUS), LocalDate.of(2024, 1, 2)),
                        tuple(Acquisition.UNRECORDED, LocalDate.of(2024, 1, 2)),
                        tuple(Acquisition.of(null), LocalDate.of(2004, 9, 30)),
                        tuple(Acquisition.of(null), LocalDate.of(2004, 10, 1)));
        assertFetchedAndCost(summary.buckets().get(0), 110.00, 0.00);
        assertFetchedAndCost(summary.buckets().get(3), 140.00, 100.00);
    }

    @Test
    void summaryFor_whenARowHasNoBuyDate_isRefused() {
        // Given
        TradeOutcomeEntity undated = row("J", AssetType.EQUITY, 120, 100, 1);
        undated.setBuyDate(null);

        // When / Then
        assertThatThrownBy(() -> summaryOf(List.of(undated)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("has no buy date");
    }

    @Test
    void summaryFor_whenRowsDifferOnlyInWhenSold_publishesEachSaleDateApart() {
        // Given -- W-088k2 cases 1, 2: two sales of one lot on 2-6-2025 and one on 3-6-2025; the engine counts the
        // holding period to each date (D-304)
        TradeOutcomeEntity first = row("K", AssetType.EQUITY, 120, 100, 1);
        TradeOutcomeEntity sameDay = row("L", AssetType.EQUITY, 130, 100, 1);
        TradeOutcomeEntity nextDay = row("M", AssetType.EQUITY, 140, 100, 1);
        nextDay.setSellDate(LocalDate.of(2025, 6, 3));

        // When
        CapitalGainsSummary summary = summaryOf(List.of(first, sameDay, nextDay));

        // Then -- 120 + 130 = 250 for 200 on 2-6-2025, 140 for 100 on 3-6-2025, by hand
        assertThat(summary.buckets()).extracting(CapitalGainsBucket::transferredOn)
                .containsExactly(LocalDate.of(2025, 6, 2), LocalDate.of(2025, 6, 3));
        assertFetchedAndCost(summary.buckets().get(0), 250.00, 200.00);
        assertFetchedAndCost(summary.buckets().get(1), 140.00, 100.00);
    }

    @Test
    void summaryFor_whenRowsDifferOnlyInTheirMaturity_publishesEachApartWithIt() {
        // Given -- two gold bond sales on one day, one lot maturing on 1-6-2025, the other recorded before V19 with none
        // (W-437b, D-1086): whether a redemption was held till maturity is the tax side's, so each keeps its own
        TradeOutcomeEntity matured = row("N", AssetType.GOLD_BOND, 120, 100, 1);
        matured.setMaturityDate(LocalDate.of(2025, 6, 1));
        TradeOutcomeEntity unrecorded = row("O", AssetType.GOLD_BOND, 130, 100, 1);
        when(instrumentService.maturityOf(any(), any())).thenAnswer(call -> call.getArgument(1));

        // When
        CapitalGainsSummary summary = summaryOf(List.of(matured, unrecorded));

        // Then
        assertThat(summary.buckets()).extracting(CapitalGainsBucket::maturesOn)
                .containsExactlyInAnyOrder(Optional.of(LocalDate.of(2025, 6, 1)), Optional.empty());
    }

    @Test
    void summaryFor_whenAnAllottedGoldBondRecordedNoMaturity_publishesTheRegisteredOne() {
        // Given -- W-540q12: an allotted lot carries no maturity, the registry does; another asset is never looked up there
        LocalDate maturesOn = LocalDate.of(2025, 6, 1);
        TradeOutcomeEntity allotted = row("N", AssetType.GOLD_BOND, 120, 100, 1);
        TradeOutcomeEntity share = row("O", AssetType.EQUITY, 130, 100, 1);
        when(instrumentService.maturityOf(allotted.getStockCode(), Optional.empty())).thenReturn(Optional.of(maturesOn));

        // When
        CapitalGainsSummary summary = summaryOf(List.of(allotted, share));

        // Then
        assertThat(summary.buckets()).extracting(CapitalGainsBucket::maturesOn)
                .containsExactlyInAnyOrder(Optional.of(maturesOn), Optional.empty());
        verify(instrumentService, times(1)).maturityOf(any(), any());
    }

    @Test
    void summaryFor_whenARowHasNoSellDate_isRefusedNamingIt() {
        // Given -- W-088k2 case 3
        TradeOutcomeEntity undated = row("N", AssetType.EQUITY, 120, 100, 1);
        undated.setSellDate(null);

        // When / Then
        assertThatThrownBy(() -> summaryOf(List.of(undated)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("The disposal N has no sell date");
    }

    @Test
    void summaryFor_whenARowHasMiscCharges_publishesThemApartFromTheCodes() {
        // When — row B's user-entered misc charge of 10 carries no code
        CapitalGainsSummary summary = summaryOf(List.of(rowsAtoC().get(1)));

        // Then — 600 fetched for 520; the misc on the sale side, beside its coded brokerage 3 and STT 0.60
        CapitalGainsBucket b = summary.buckets().getFirst();
        assertFetchedAndCost(b, 600.00, 520.00);
        assertCanonical(10.00, b.amounts().transfer().miscRupees());
        assertThat(b.amounts().transfer().rupeesByCode()).containsOnlyKeys("BROKERAGE", "STT");
    }

    @Test
    void summaryFor_whenAFundIsSoldBesideEquity_publishesItsOwnBucketWithTheFundsShares() {
        // Given — the fund's shares registered for the year it was sold in, 2025-2026
        TradeOutcomeEntity fund = charged(row("D", AssetType.MUTUAL_FUND, 50, 40, 10), 0, 0);
        FundShares shares = new FundShares(9_650, 120, 0, 0, 0);
        when(instrumentFundSharesService.sharesFor("STOCK-D", new FinancialYear(2025))).thenReturn(Optional.of(shares));

        // When
        CapitalGainsSummary summary = summaryOf(List.of(rowsAtoC().get(2), fund));

        // Then — 50 × 10 = 500 fetched for 40 × 10 = 400, apart from the equity
        assertThat(summary.buckets()).hasSize(2);
        CapitalGainsBucket fundBucket = summary.buckets().stream()
                .filter(b -> b.assetType() == AssetType.MUTUAL_FUND).findFirst().orElseThrow();
        assertThat(fundBucket.fundShares()).contains(shares);
        assertFetchedAndCost(fundBucket, 500.00, 400.00);
    }

    @Test
    void summaryFor_whenAnExchangeTradedFundIsSold_publishesTheFundsSharesOrNamesThemAsMissing() {
        // Given — W-650h: two of them, stored as shares are; one's figures for 2025-2026 are registered
        TradeOutcomeEntity known = charged(row("D", AssetType.EQUITY, 50, 40, 10), 0, 0);
        TradeOutcomeEntity unknown = charged(row("E", AssetType.EQUITY, 50, 40, 10), 0, 0);
        FundShares shares = new FundShares(9_990, 10, 0, 0, 0);
        when(instrumentService.kindsOf(Set.of("STOCK-D", "STOCK-E"))).thenReturn(
                Map.of("STOCK-D", InstrumentKind.EXCHANGE_TRADED_FUND, "STOCK-E", InstrumentKind.EXCHANGE_TRADED_FUND));
        when(instrumentFundSharesService.sharesFor("STOCK-D", new FinancialYear(2025))).thenReturn(Optional.of(shares));
        when(instrumentFundSharesService.sharesFor("STOCK-E", new FinancialYear(2025))).thenReturn(Optional.empty());

        // When
        CapitalGainsSummary summary = summaryOf(List.of(known, unknown));

        // Then
        assertThat(summary.buckets()).singleElement().satisfies(bucket -> {
            assertThat(bucket.assetType()).isEqualTo(AssetType.EQUITY);
            assertThat(bucket.instrumentKind()).contains(InstrumentKind.EXCHANGE_TRADED_FUND);
            assertThat(bucket.fundShares()).contains(shares);
        });
        assertThat(summary.salesWithoutFacts()).singleElement().satisfies(sale -> assertThat(sale.missing())
                .contains("The fund STOCK-E was sold in 2025-2026 but its holdings shares for that year are not registered"));
    }

    @Test
    void summaryFor_whenABondIsSold_publishesItsOwnBucketWithTheBondsFacts() {
        // Given -- the bond's facts registered (W-437c, D-1088)
        TradeOutcomeEntity bond = charged(row("E", AssetType.BOND, 1_050, 1_000, 2), 0, 0);
        BondFacts facts = new BondFacts(true, false);
        when(instrumentService.bondFactsOf("STOCK-E")).thenReturn(Optional.of(facts));

        // When
        CapitalGainsSummary summary = summaryOf(List.of(rowsAtoC().get(2), bond));

        // Then -- 1,050 × 2 = 2,100 fetched for 1,000 × 2 = 2,000, apart from the equity
        CapitalGainsBucket bondBucket = summary.buckets().stream()
                .filter(b -> b.assetType() == AssetType.BOND).findFirst().orElseThrow();
        assertThat(bondBucket.bondFacts()).contains(facts);
        assertThat(bondBucket.fundShares()).isEmpty();
        assertFetchedAndCost(bondBucket, 2_100.00, 2_000.00);
    }

    @Test
    void summaryFor_whenABondsFactsAreNotRegistered_listsTheSaleNamingTheBondAndTheRoute() {
        // Given
        TradeOutcomeEntity bond = row("F", AssetType.BOND, 1_050, 1_000, 1);
        when(instrumentService.bondFactsOf("STOCK-F")).thenReturn(Optional.empty());

        // When
        CapitalGainsSummary summary = summaryOf(List.of(bond));

        // Then
        assertThat(summary.buckets()).isEmpty();
        assertThat(summary.salesWithoutFacts()).singleElement().satisfies(sale -> {
            assertThat(sale.stockCode()).isEqualTo("STOCK-F");
            assertThat(sale.missing()).contains("The bond STOCK-F was sold but its facts are not registered")
                    .contains("POST /api/v1/admin/portfolio/instruments/confirmations");
            assertThat(sale.reason()).isEqualTo(MissingSaleFact.BOND_FACTS_NOT_REGISTERED);
            assertThat(sale.saleTransactionId()).as("a row that names no sale").isEmpty();
        });
    }

    @Test
    void summaryFor_whenAFundsSharesAreNotRegisteredForTheYear_listsTheSaleAndKeepsTheOthers() {
        // Given — W-437a: a fund's term and rate turn on its shares, so none is never read as a default
        TradeOutcomeEntity fund = charged(row("D", AssetType.MUTUAL_FUND, 50, 40, 10), 0, 0);
        when(instrumentFundSharesService.sharesFor("STOCK-D", new FinancialYear(2025))).thenReturn(Optional.empty());
        fund.setStockName("Fund D");

        // When — sold beside the share row C
        CapitalGainsSummary summary = summaryOf(List.of(rowsAtoC().get(2), fund));

        // Then — the share's bucket stands; the fund's sale of 2 June 2025 is named, in no bucket
        assertThat(summary.buckets()).singleElement().satisfies(bucket -> assertThat(bucket.assetType()).isEqualTo(AssetType.EQUITY));
        assertThat(summary.salesWithoutFacts()).singleElement().satisfies(sale -> {
            assertThat(sale.assetType()).isEqualTo(AssetType.MUTUAL_FUND);
            assertThat(sale.soldOn()).isEqualTo(LocalDate.of(2025, 6, 2));
            assertThat(sale.quantity()).isEqualTo(10.0);
            assertThat(sale.missing())
                    .contains("The fund STOCK-D was sold in 2025-2026 but its holdings shares for that year are not registered");
            assertThat(sale.reason()).isEqualTo(MissingSaleFact.FUND_SHARES_NOT_REGISTERED);
            assertThat(sale.stockName()).contains("Fund D");
        });
    }

    @Test
    void summaryFor_whenASaleBoreChargesWithoutABreakdown_namesItAndKeepsTheRest() {
        // Given — a migrated sale of two lots: ₹20 and ₹12.50 on their purchases, no breakdown, so what they were is unknown
        TradeOutcomeEntity migrated = charged(row("E", AssetType.EQUITY, 120, 100, 10), 0, 0);
        migrated.setBuyBrokerCharges(20);
        migrated.setBuyChargeBreakup(Map.of());
        migrated.setSourceSellTransactionId("SALE-E");
        migrated.setStockName("Stock E Limited");
        TradeOutcomeEntity secondLot = charged(row("E", AssetType.EQUITY, 120, 90, 5), 0, 0);
        secondLot.setId("E2");
        secondLot.setBuyBrokerCharges(12.50);
        secondLot.setBuyChargeBreakup(null);
        secondLot.setSourceSellTransactionId("SALE-E");
        when(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndSellDateBetween(eq(EMAIL), any(), any(), any()))
                .thenReturn(List.of(rowsAtoC().getFirst(), migrated, secondLot));

        // When
        CapitalGainsSummary summary = service.summaryFor(EMAIL, YEAR, TradeHolders.PORTFOLIO_HOLDER);

        // Then — sale A's bucket stands; the sale of 15 is named once, with the 20 + 12.50 to break down
        assertThat(summary.buckets()).singleElement().satisfies(bucket -> assertThat(bucket.amounts().considerationRupees()).isEqualTo(1200.0));
        assertThat(summary.salesWithoutFacts()).singleElement().satisfies(sale -> {
            assertThat(sale.stockCode()).isEqualTo("STOCK-E");
            assertThat(sale.quantity()).isEqualTo(15.0);
            assertThat(sale.missing()).contains("₹32.5 on its purchase and ₹0.0 on its sale")
                    .contains("/api/v1/me/portfolio/transactions/SALE-E/charges-by-code");
            assertThat(sale.reason()).isEqualTo(MissingSaleFact.CHARGES_WITHOUT_BREAKDOWN);
            assertThat(sale.stockName()).contains("Stock E Limited");
            assertThat(sale.saleTransactionId()).contains("SALE-E");
        });
    }

    @Test
    void summaryFor_whenTheYearIsInTheMigrationsForm_isRefused() {
        // When / Then
        assertThatThrownBy(() -> service.summaryFor(EMAIL, "FY2025-26", TradeHolders.PORTFOLIO_HOLDER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("such as 2025-2026");
    }

    @Test
    void summaryFor_whenTheYearsAreNotConsecutive_isRefused() {
        // When / Then
        assertThatThrownBy(() -> service.summaryFor(EMAIL, "2025-2027", TradeHolders.PORTFOLIO_HOLDER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("2025-2027");
    }

    @Test
    void summaryFor_whenTheYearIs2025To2026_asksForThatHoldersSalesOfTheYear() {
        // When
        summaryOf(List.of());

        // Then
        verify(tradeOutcomeRepository).findByEmailAndAccountHolderIdAndSellDateBetween(EMAIL, TradeHolders.OWN_ID, LocalDate.of(2025, 4, 1),
                LocalDate.of(2026, 3, 31));
    }

    @Test
    void summaryFor_whenComputed_isAsOfTheClocksInstant() {
        // When
        CapitalGainsSummary summary = summaryOf(List.of());

        // Then — the fixed clock's own instant, so a computation pinning what it ran against can be tested (W-386f)
        assertThat(summary.asOf()).isEqualTo(Instant.parse("2026-11-30T04:30:00Z"));
    }

    @Test
    void summaryFor_whenNothingWasSold_publishesNoBuckets() {
        // When
        CapitalGainsSummary summary = summaryOf(List.of());

        // Then
        assertThat(summary.buckets()).isEmpty();
        assertThat(summary.financialYear()).isEqualTo(YEAR);
        assertThat(summary.portfolioComputationRef()).startsWith("trade_outcomes:");
    }

    @Test
    void summaryFor_whenARowsAmountChanges_namesAnotherComputation() {
        // Given
        String before = summaryOf(rowsAtoC()).portfolioComputationRef();
        String again = summaryOf(rowsAtoC()).portfolioComputationRef();
        List<TradeOutcomeEntity> changed = rowsAtoC();
        changed.get(2).setSellPrice(501);

        // When
        String after = summaryOf(changed).portfolioComputationRef();

        // Then
        assertThat(again).isEqualTo(before);
        assertThat(after).isNotEqualTo(before);
    }

    @Test
    void summaryFor_whenOnlyARowsChargeChanges_namesAnotherComputation() {
        // Given — the same sale and cost; only row C's sale-side STT differs, which can change the gain the engine nets
        String before = summaryOf(rowsAtoC()).portfolioComputationRef();
        List<TradeOutcomeEntity> changed = rowsAtoC();
        changed.get(2).setSellChargeBreakup(Map.of("BROKERAGE", 6.0, "STT", 1.10));

        // When
        String after = summaryOf(changed).portfolioComputationRef();

        // Then
        assertThat(after).isNotEqualTo(before);
    }

    @Test
    void summaryFor_whenARowRecordsEachSidesVenue_publishesThemApart() {
        // Given -- bought on BSE for delivery, sold on NSE for delivery (D-295)
        TradeOutcomeEntity row = soldWithStt(row("V", AssetType.EQUITY, 120, 100, 1));
        row.setBuyExchangeName("BSE");
        row.setBuySegment(TradeSegment.DELIVERY);
        row.setSellExchangeName("NSE");
        row.setSellSegment(TradeSegment.DELIVERY);

        // When
        CapitalGainsBucket only = summaryOf(List.of(row)).buckets().getFirst();

        // Then
        assertThat(only.acquisitionVenue()).isEqualTo(new TradeVenue(Optional.of("BSE"),
                Optional.of(TradeSegment.DELIVERY)));
        assertThat(only.transferVenue()).isEqualTo(new TradeVenue(Optional.of("NSE"),
                Optional.of(TradeSegment.DELIVERY)));
    }

    @Test
    void summaryFor_whenARowPredatesTheVenues_publishesThemUnrecorded() {
        // Given -- a row written before W-088j2b: no per-side venue, though the old exchange_name is set
        TradeOutcomeEntity row = soldWithStt(row("W", AssetType.EQUITY, 120, 100, 1));
        row.setExchangeName("NSE");

        // When
        CapitalGainsBucket only = summaryOf(List.of(row)).buckets().getFirst();

        // Then -- the old field is not read for tax: which side it described depended on the writer
        assertThat(only.acquisitionVenue()).isEqualTo(TradeVenue.UNRECORDED);
        assertThat(only.transferVenue()).isEqualTo(TradeVenue.UNRECORDED);
    }

    @Test
    void summaryFor_whenRowsDifferOnlyInTheSalesExchange_publishesThemApart() {
        // Given -- one key but for where the sale was entered into
        TradeOutcomeEntity onNse = soldWithStt(row("X", AssetType.EQUITY, 110, 100, 1));
        onNse.setSellExchangeName("NSE");
        TradeOutcomeEntity offMarket = soldWithStt(row("Y", AssetType.EQUITY, 130, 100, 1));

        // When
        CapitalGainsSummary summary = summaryOf(List.of(onNse, offMarket));

        // Then -- two buckets: 110 for 100 and 130 for 100, by hand
        assertThat(summary.buckets()).extracting(b -> b.transferVenue().exchange())
                .containsExactly(Optional.of("NSE"), Optional.empty());
        assertFetchedAndCost(summary.buckets().get(0), 110.00, 100.00);
        assertFetchedAndCost(summary.buckets().get(1), 130.00, 100.00);
    }

    private static TradeOutcomeEntity ofUnknownCost(String id, String saleId, double quantity) {
        TradeOutcomeEntity unknown = row(id, AssetType.EQUITY, 1500.0, 0.0, quantity);
        unknown.setStockCode("INFY");
        unknown.setSourceSellTransactionId(saleId);
        unknown.setStockName("Infosys");
        unknown.setBuyDate(LocalDate.of(2019, 3, 31));
        unknown.setSellDate(LocalDate.of(2021, 6, 10));
        unknown.setCostEvidence(CostEvidence.UNKNOWN_COST);
        unknown.setAcquisitionDateBound(AcquisitionDateBound.ON_OR_BEFORE);
        return unknown;
    }

    @Test
    void summaryFor_whenASaleRestsOnUnknownCost_listsItOnceAndShowsTheOthers() {
        // Given — one sale of 150 INFY took lots of 100 and 50 of unknown cost (W-741); 40 TCS bought at ₹1,000 fetched ₹1,800 each
        TradeOutcomeEntity known = row("tcs-1", AssetType.EQUITY, 1800.0, 1000.0, 40.0);
        known.setStockCode("TCS");
        known.setBuyDate(LocalDate.of(2019, 5, 2));
        known.setSellDate(LocalDate.of(2021, 8, 1));
        when(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndSellDateBetween(eq(EMAIL), any(), any(), any()))
                .thenReturn(List.of(ofUnknownCost("infy-1", "sale-1", 100.0), ofUnknownCost("infy-2", "sale-1", 50.0), known));

        // When
        CapitalGainsSummary summary = service.summaryFor(EMAIL, "2021-2022", TradeHolders.PORTFOLIO_HOLDER);

        // Then — 40 x 1,800 and 40 x 1,000; nothing of the 150 at a cost of nil
        assertThat(summary.buckets()).hasSize(1);
        assertFetchedAndCost(summary.buckets().getFirst(), 72000.0, 40000.0);
        assertThat(summary.salesWithoutFacts()).singleElement().satisfies(sale -> {
            assertThat(sale.stockCode()).isEqualTo("INFY");
            assertThat(sale.quantity()).isEqualTo(150.0);
            assertThat(sale.soldOn()).isEqualTo(LocalDate.of(2021, 6, 10));
            assertThat(sale.missing()).isEqualTo("The sale of 150 INFY on 2021-06-10 rests on an opening of unknown cost;"
                    + " state its cost to compute this year");
            assertThat(sale.reason()).isEqualTo(MissingSaleFact.COST_NOT_KNOWN);
            assertThat(sale.stockName()).contains("Infosys");
            assertThat(sale.saleTransactionId()).contains("sale-1");
        });
    }

    @Test
    void summaryFor_whenRowIsStatedOpeningWithExactDate_computesTheYear() {
        // Given — W-586c figure 2: 40 TCS bought at ₹1,000, exact 2019-05-02, sold on 2024-08-01 at ₹1,800
        TradeOutcomeEntity stated = row("tcs-1", AssetType.EQUITY, 1800.0, 1000.0, 40.0);
        stated.setStockCode("TCS");
        stated.setBuyDate(LocalDate.of(2019, 5, 2));
        stated.setSellDate(LocalDate.of(2024, 8, 1));
        stated.setCostEvidence(CostEvidence.STATED_OPENING);
        stated.setAcquisitionDateBound(AcquisitionDateBound.EXACT);
        when(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndSellDateBetween(eq(EMAIL), any(), any(), any())).thenReturn(List.of(stated));

        // When
        CapitalGainsSummary summary = service.summaryFor(EMAIL, "2024-2025", TradeHolders.PORTFOLIO_HOLDER);

        // Then
        assertThat(summary.buckets()).hasSize(1);
        assertFetchedAndCost(summary.buckets().getFirst(), 72000.0, 40000.0);
    }

    @Test
    void summaryFor_whenRowHasBoundedAcquisitionDate_placesItInItsOwnBucketWithBound() {
        // Given — W-597 C1: bounded rows are no longer refused here; the bound joins the bucket key
        TradeOutcomeEntity exact = row("tcs-exact", AssetType.EQUITY, 1800.0, 1000.0, 40.0);
        exact.setStockCode("TCS");
        exact.setBuyDate(LocalDate.of(2019, 5, 2));
        exact.setSellDate(LocalDate.of(2024, 8, 1));
        exact.setCostEvidence(CostEvidence.STATED_OPENING);
        exact.setAcquisitionDateBound(AcquisitionDateBound.EXACT);
        TradeOutcomeEntity bounded = row("tcs-bounded", AssetType.EQUITY, 1800.0, 1000.0, 40.0);
        bounded.setStockCode("TCS");
        bounded.setBuyDate(LocalDate.of(2019, 5, 2));
        bounded.setSellDate(LocalDate.of(2024, 8, 1));
        bounded.setCostEvidence(CostEvidence.STATED_OPENING);
        bounded.setAcquisitionDateBound(AcquisitionDateBound.ON_OR_BEFORE);
        when(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndSellDateBetween(eq(EMAIL), any(), any(), any()))
                .thenReturn(List.of(exact, bounded));

        // When
        CapitalGainsSummary summary = service.summaryFor(EMAIL, "2024-2025", TradeHolders.PORTFOLIO_HOLDER);

        // Then — two separate buckets, one EXACT and one ON_OR_BEFORE
        assertThat(summary.buckets()).extracting(CapitalGainsBucket::acquiredOnBound)
                .containsExactlyInAnyOrder(AcquisitionDateBound.EXACT, AcquisitionDateBound.ON_OR_BEFORE);
    }

    @Test
    void summaryFor_whenOneEquityIsRegisteredAsBusinessTrust_carriesKindAndKeepsItApartFromUnregisteredSales() {
        // Given — W-600 C1/C2: registered REIT and unregistered equity share every other fact, yet stay in separate buckets
        TradeOutcomeEntity reit = row("reit", AssetType.EQUITY, 350.0, 300.0, 10.0);
        reit.setStockCode("EMBASSY");
        TradeOutcomeEntity share = row("share", AssetType.EQUITY, 350.0, 300.0, 10.0);
        share.setStockCode("INFY");
        when(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndSellDateBetween(eq(EMAIL), any(), any(), any()))
                .thenReturn(List.of(reit, share));
        when(instrumentService.kindsOf(Set.of("EMBASSY", "INFY"))).thenReturn(Map.of("EMBASSY", InstrumentKind.REIT));

        // When
        CapitalGainsSummary summary = service.summaryFor(EMAIL, YEAR, TradeHolders.PORTFOLIO_HOLDER);

        // Then
        assertThat(summary.buckets()).extracting(CapitalGainsBucket::instrumentKind)
                .containsExactlyInAnyOrder(Optional.of(InstrumentKind.REIT), Optional.empty());
    }

    @Test
    void summaryFor_whenDonorGiftsEsopAndPurchaseLots_publishesGiftsMadeWithAcquisitionModes() {
        // Given — W-581 C2: donor's GIFT debit paired with credits from an ESOP lot and a purchase lot
        LocalDate giftDate = LocalDate.of(2025, 6, 1);
        SecurityMovementEntity esopLot = new SecurityMovementEntity();
        esopLot.setId("m-esop");
        esopLot.setAccountHolderId(TradeHolders.OWN_ID);
        esopLot.setAssetType(AssetType.EQUITY);
        esopLot.setDirection(MovementDirection.CREDIT);
        esopLot.setReasonCode(MovementReasonCode.ESOP_CREDIT);
        esopLot.setQuantity(10.0);
        esopLot.setMovementDate(LocalDate.of(2024, 1, 10));

        SecurityMovementEntity debit = new SecurityMovementEntity();
        debit.setId("m-debit");
        debit.setAccountHolderId(TradeHolders.OWN_ID);
        debit.setAssetType(AssetType.EQUITY);
        debit.setDirection(MovementDirection.DEBIT);
        debit.setReasonCode(MovementReasonCode.GIFT);
        debit.setQuantity(15.0);
        debit.setMovementDate(giftDate);

        SecurityMovementEntity esopCredit = giftCredit("m-credit-1", "m-esop", 10.0, giftDate);

        SecurityMovementEntity purchaseCredit = giftCredit("m-credit-2", "tx-buy-1", 5.0, giftDate);

        SecurityMovementEntity unknownCredit = giftCredit("m-credit-3", "lot-without-record", 2.0, giftDate);

        TransactionEntity buy = new TransactionEntity();
        buy.setId("tx-buy-1");
        when(transactionRepository.findById("tx-buy-1")).thenReturn(Optional.of(buy));
        when(transactionRepository.findById("lot-without-record")).thenReturn(Optional.empty());
        when(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndSellDateBetween(eq(EMAIL), any(), any(), any())).thenReturn(List.of());
        when(securityMovementRepository.findGiftsMade(EMAIL, TradeHolders.OWN_ID, LocalDate.of(2025, 4, 1), LocalDate.of(2026, 3, 31)))
                .thenReturn(List.of(debit));
        when(securityMovementRepository.findByEmailAndCounterpartyMovementIdInAndDirectionAndVoidedFalse(EMAIL, List.of("m-debit"),
                MovementDirection.CREDIT)).thenReturn(List.of(esopCredit, purchaseCredit, unknownCredit));
        when(securityMovementRepository.findByEmailAndIdInAndVoidedFalse(EMAIL, List.of("m-esop", "tx-buy-1", "lot-without-record")))
                .thenReturn(List.of(esopLot));

        // When
        CapitalGainsSummary summary = service.summaryFor(EMAIL, YEAR, TradeHolders.PORTFOLIO_HOLDER);

        // Then
        assertThat(summary.giftsMade()).containsExactly(
                new CapitalGainsGift(AssetType.EQUITY, AcquisitionMode.ESOP, 10.0, giftDate),
                new CapitalGainsGift(AssetType.EQUITY, AcquisitionMode.PURCHASE, 5.0, giftDate),
                new CapitalGainsGift(AssetType.EQUITY, AcquisitionMode.UNRECORDED, 2.0, giftDate));
    }

    /** A recipient's credit paired with the donor's debit {@code m-debit}, taken from the named lot. */
    private static SecurityMovementEntity giftCredit(String id, String lotIdentity, double quantity, LocalDate on) {
        SecurityMovementEntity credit = new SecurityMovementEntity();
        credit.setId(id);
        credit.setAccountHolderId("receiver-id");
        credit.setAssetType(AssetType.EQUITY);
        credit.setDirection(MovementDirection.CREDIT);
        credit.setReasonCode(MovementReasonCode.GIFT);
        credit.setCounterpartyMovementId("m-debit");
        credit.setCounterpartyLotId(lotIdentity);
        credit.setQuantity(quantity);
        credit.setMovementDate(on);
        return credit;
    }

    @Test
    void summaryFor_whenAGiftRecordsNoAssetType_refusesRatherThanGuessing() {
        // Given — W-581 review: a gift debit with no asset type and no paired credit
        SecurityMovementEntity debit = new SecurityMovementEntity();
        debit.setId("m-debit-untyped");
        debit.setAccountHolderId(TradeHolders.OWN_ID);
        debit.setDirection(MovementDirection.DEBIT);
        debit.setReasonCode(MovementReasonCode.GIFT);
        debit.setQuantity(1.0);
        debit.setMovementDate(LocalDate.of(2025, 6, 1));
        when(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndSellDateBetween(eq(EMAIL), any(), any(), any())).thenReturn(List.of());
        when(securityMovementRepository.findGiftsMade(eq(EMAIL), any(), any(), any())).thenReturn(List.of(debit));

        // When / Then
        assertThatThrownBy(() -> service.summaryFor(EMAIL, YEAR, TradeHolders.PORTFOLIO_HOLDER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Gift movement m-debit-untyped records no asset type");
    }
}
