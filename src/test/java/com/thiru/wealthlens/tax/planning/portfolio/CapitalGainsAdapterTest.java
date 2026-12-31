package com.thiru.wealthlens.tax.planning.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.holding.dto.Acquisition;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.PreviousOwnerAcquisition;
import com.thiru.wealthlens.portfolio.instrument.dto.BondFacts;
import com.thiru.wealthlens.portfolio.instrument.dto.FundShares;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsAmounts;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsBucket;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsGift;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsSales;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsSummary;
import com.thiru.wealthlens.portfolio.profitloss.dto.SideCharges;
import com.thiru.wealthlens.portfolio.profitloss.dto.SoldStock;
import com.thiru.wealthlens.portfolio.profitloss.dto.enums.SttEvidence;
import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.trade.dto.SaleWithoutFacts;
import com.thiru.wealthlens.portfolio.trade.dto.TradeVenue;
import com.thiru.wealthlens.portfolio.trade.dto.enums.MissingSaleFact;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Charge;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.ChargeSide;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.SideVenue;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.workspace.ComputationRefusal;
import com.thiru.wealthlens.testsupport.TradeHolders;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Each read-model bucket's term and the facts the special-rate provisions turn on, passed to the engine as
 * {@code portfolio} recorded them; which part they make is the rule data's ({@code CapitalGainsNodeTest}; D-289).
 */
@ExtendWith(MockitoExtension.class)
class CapitalGainsAdapterTest {

    private static final String EMAIL = "user@example.com";
    private static final TaxYearId YEAR = TaxYearId.of(2025);
    private static final LocalDate ACQUIRED_ON = LocalDate.of(2023, 4, 3);

    private static final LocalDate TRANSFERRED_ON = LocalDate.of(2025, 6, 10);
    private static final Instant AS_OF = Instant.parse("2026-04-15T10:00:00Z");

    @Mock
    private CapitalGainsSummaryService capitalGainsSummaryService;
    @Mock
    private InstrumentService instrumentService;

    @Mock
    private HeldTradeService heldTradeService;

    @Mock
    private TaxLaw taxLaw;

    @InjectMocks
    private CapitalGainsAdapter adapter;

    private static CapitalGainsBucket bucket(AssetType assetType, SttEvidence sttOnAcquisition,
            SttEvidence sttOnTransfer, double considerationRupees) {
        return new CapitalGainsBucket(assetType, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), sttOnAcquisition, sttOnTransfer,
                TradeVenue.UNRECORDED, TradeVenue.UNRECORDED,
                Acquisition.of(null), ACQUIRED_ON, TRANSFERRED_ON, Optional.empty(), Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), amounts(considerationRupees), Optional.empty(), AcquisitionDateBound.EXACT, PreviousOwnerAcquisition.UNSTATED);
    }

    /** Disposals that fetched {@code considerationRupees}, at no cost and no charge. */
    private static CapitalGainsAmounts amounts(double considerationRupees) {
        return new CapitalGainsAmounts(considerationRupees, 0, SideCharges.NONE, SideCharges.NONE);
    }

    /** Long-term equity sold with STT, its buy without, acquired as stated. */
    private static CapitalGainsBucket boughtWithoutStt(Acquisition acquisition, LocalDate acquiredOn) {
        return new CapitalGainsBucket(AssetType.EQUITY, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), SttEvidence.NOT_PAID, SttEvidence.PAID, TradeVenue.UNRECORDED, TradeVenue.UNRECORDED, acquisition, acquiredOn, TRANSFERRED_ON, Optional.empty(), Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), amounts(1000.50), Optional.empty(), AcquisitionDateBound.EXACT, PreviousOwnerAcquisition.UNSTATED);
    }

    private CapitalGainsInput inputOf(CapitalGainsBucket... buckets) {
        when(capitalGainsSummaryService.summaryFor(anyString(), anyString(), any(), any()))
                .thenReturn(new CapitalGainsSummary(EMAIL, "2025-2026", List.of(buckets), AS_OF, "trade_outcomes:ref"));
        return adapter.inputFor(EMAIL, TradeHolders.PORTFOLIO_HOLDER, YEAR);
    }

    private CapitalGainsInput.Bucket onlyBucketOf(CapitalGainsBucket bucket) {
        CapitalGainsInput input = inputOf(bucket);
        assertThat(input.buckets()).hasSize(1);
        return input.buckets().getFirst();
    }

    @Test
    void inputFor_whenDisposalIsABuyback_passesItsAction() {
        // Given
        CapitalGainsBucket recorded = new CapitalGainsBucket(AssetType.EQUITY, Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), SttEvidence.UNKNOWN, SttEvidence.UNKNOWN, TradeVenue.UNRECORDED, TradeVenue.UNRECORDED,
                Acquisition.of(null), ACQUIRED_ON, TRANSFERRED_ON, Optional.empty(), Optional.empty(), Optional.empty(),
                List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), amounts(100),
                Optional.of(CorporateActionType.BUYBACK), AcquisitionDateBound.EXACT, PreviousOwnerAcquisition.UNSTATED);

        // When / Then
        assertThat(onlyBucketOf(recorded).facts().disposalAction()).contains("BUYBACK");
    }

    @Test
    void inputFor_whileATradeIsHeldForTheOwnersAnswer_refusesWithoutReadingTheSummary() {
        // Given — a held buy or sale would change this year's gains or a later one's (W-440e3)
        doThrow(new BadRequestException("1 trades are held for your answer")).when(heldTradeService)
                .requireNoneOpen(any(), eq("computing tax on the portfolio's capital gains"));

        // When / Then
        assertThatThrownBy(() -> adapter.inputFor(EMAIL, TradeHolders.PORTFOLIO_HOLDER, TaxYearId.of(2025)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("held for your answer");
        verifyNoInteractions(capitalGainsSummaryService);
    }

    /** W-650a: a view may show the rest of the year, a tax may not be computed without the sale. */
    @Test
    void inputFor_whenASaleLacksAFact_refusesWhatGainsForShows() {
        // Given
        SaleWithoutFacts sale = new SaleWithoutFacts(AssetType.MUTUAL_FUND, "FUND", TRANSFERRED_ON, 4, "FUND's shares are not registered",
                MissingSaleFact.FUND_SHARES_NOT_REGISTERED, Optional.of("sale-1"), Optional.of("Fund"));
        when(capitalGainsSummaryService.summaryFor(anyString(), anyString(), any(), any())).thenReturn(new CapitalGainsSummary(EMAIL,
                "2025-2026", List.of(bucket(AssetType.EQUITY, SttEvidence.PAID, SttEvidence.PAID, 100)), AS_OF, "trade_outcomes:ref",
                Map.of(), List.of(), List.of(sale)));

        when(instrumentService.namesOf(Set.of("FUND"))).thenReturn(Map.of("FUND", "Fund On File"));

        // When
        CapitalGainsAdapter.PortfolioGains gains = adapter.gainsFor(EMAIL, TradeHolders.PORTFOLIO_HOLDER, YEAR);

        // Then
        assertThat(gains.input().buckets()).hasSize(1);
        assertThat(gains.salesWithoutFacts()).containsExactly(sale);
        assertThatThrownBy(() -> adapter.inputFor(EMAIL, TradeHolders.PORTFOLIO_HOLDER, YEAR))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("FUND's shares are not registered")
                .extracting(refused -> ((ExplainedRefusalException) refused).getFacts()).isEqualTo(new ComputationRefusal(
                        ComputationRefusal.Reason.FUND_SHARES_NOT_REGISTERED, Optional.of("FUND"), Optional.of(TRANSFERRED_ON),
                        Optional.of("sale-1"), Optional.of("Fund On File")));
    }

    /** W-762: a sale of nothing at no cost joins no bucket, so its name must not be read as the next one's. */
    @Test
    void salesFor_whenASaleIsNil_namesTheOthersAsTheirOwn() {
        // Given
        CapitalGainsSummary summary = new CapitalGainsSummary(EMAIL, "2025-2026", List.of(bucket(AssetType.EQUITY, SttEvidence.PAID, SttEvidence.PAID, 0),
                bucket(AssetType.EQUITY, SttEvidence.NOT_PAID, SttEvidence.PAID, 100)), AS_OF, "trade_outcomes:ref");
        SoldStock tcs = new SoldStock("TCS", "TCS Ltd", 1, "S2", "L2");
        when(capitalGainsSummaryService.salesFor(eq(EMAIL), eq("2025-2026"), eq(TradeHolders.PORTFOLIO_HOLDER), any()))
                .thenReturn(new CapitalGainsSales(summary, List.of(new SoldStock("INFY", "INFY Ltd", 1, "S1", "L1"), tcs)));

        // When
        CapitalGainsAdapter.PortfolioSales sales = adapter.salesFor(EMAIL, TradeHolders.PORTFOLIO_HOLDER, YEAR);

        // Then
        assertThat(sales.gains().input().buckets()).hasSize(1);
        assertThat(sales.sold()).containsExactly(tcs);
    }

    @Test
    void inputFor_whenTheYearIs2025_asksForPortfoliosFinancialYear() {
        // When
        CapitalGainsInput input = inputOf();

        // Then — portfolio's TLocalDate form; pinned to the summary's run
        verify(capitalGainsSummaryService).summaryFor(eq(EMAIL), eq("2025-2026"), eq(TradeHolders.PORTFOLIO_HOLDER), any());
        assertThat(input.asOf()).isEqualTo(AS_OF);
        assertThat(input.portfolioComputationRef()).isEqualTo("trade_outcomes:ref");
    }

    @Test
    void inputFor_whenEquityWasPurchased_passesItsFactsThrough() {
        // When — STT paid on the buy, nothing on record for the sale, so a read of the wrong side fails
        CapitalGainsInput.Bucket bucket = onlyBucketOf(bucket(AssetType.EQUITY,
                SttEvidence.PAID, SttEvidence.UNKNOWN, 1000.50));

        // Then
        assertThat(bucket.consideration()).isEqualTo(Money.of("1000.50"));
        assertThat(bucket.cost()).isEqualTo(Money.ZERO);
        assertThat(bucket.charges()).isEmpty();
        assertThat(bucket.facts()).isEqualTo(new BucketFacts("EQUITY", "PAID", "UNKNOWN", "PURCHASE", Optional.empty(),
                ACQUIRED_ON, TRANSFERRED_ON, SideVenue.UNRECORDED, SideVenue.UNRECORDED, Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED"));
    }

    @Test
    void inputFor_whenLongTermEquityWasABonusAllotment_passesTheCorporateActionThrough() {
        // When — STT on the sale only; whether S.O. 5054(E) waives the buy's is the rule data's (W-088f2b)
        CapitalGainsInput.Bucket bucket = onlyBucketOf(boughtWithoutStt(Acquisition.of(CorporateActionType.BONUS),
                LocalDate.of(2020, 1, 10)));

        // Then
        assertThat(bucket.facts()).isEqualTo(new BucketFacts("EQUITY", "NOT_PAID", "PAID", "CORPORATE_ACTION",
                Optional.of("BONUS"), LocalDate.of(2020, 1, 10), TRANSFERRED_ON, SideVenue.UNRECORDED,
                SideVenue.UNRECORDED, Map.of(), Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED"));
    }

    @Test
    void inputFor_whenTheAcquisitionWasNotRecorded_saysSo() {
        // When — a row written before the acquisition was kept
        CapitalGainsInput.Bucket bucket = onlyBucketOf(boughtWithoutStt(Acquisition.UNRECORDED,
                LocalDate.of(2003, 6, 1)));

        // Then
        assertThat(bucket.facts().acquisitionMode()).isEqualTo("UNRECORDED");
        assertThat(bucket.facts().corporateAction()).isEmpty();
        assertThat(bucket.facts().acquiredOn()).isEqualTo(LocalDate.of(2003, 6, 1));
    }

    @Test
    void inputFor_whenTheAssetIsAFund_passesTheAssetThrough() {
        // When — no row covers a fund unit yet; the engine refuses it, not the adapter
        CapitalGainsInput.Bucket bucket = onlyBucketOf(bucket(AssetType.MUTUAL_FUND, SttEvidence.NOT_PAID,
                SttEvidence.PAID, 10));

        // Then
        assertThat(bucket.facts().assetKind()).isEqualTo("MUTUAL_FUND");
    }

    @Test
    void inputFor_whenTheBucketBoreCharges_passesEachAsItself() {
        // Given — the buy's STT recorded as nil, the sale's misc entered by hand; no misc on the buy
        CapitalGainsBucket charged = new CapitalGainsBucket(AssetType.EQUITY, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), SttEvidence.NOT_PAID,
                SttEvidence.PAID, TradeVenue.UNRECORDED, TradeVenue.UNRECORDED, Acquisition.of(null), ACQUIRED_ON,
                TRANSFERRED_ON, Optional.empty(), Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), new CapitalGainsAmounts(1200, 1000,
                        new SideCharges(Map.of("BROKERAGE", 5.0, "STT", 0.0), 0),
                        new SideCharges(Map.of("BROKERAGE", 7.0), 10)), Optional.empty(), AcquisitionDateBound.EXACT, PreviousOwnerAcquisition.UNSTATED);

        // When
        CapitalGainsInput.Bucket bucket = onlyBucketOf(charged);

        // Then — a code is a fact, so the nil STT passes too; which charges reduce the gain is the engine's
        assertThat(bucket.consideration()).isEqualTo(Money.of("1200"));
        assertThat(bucket.cost()).isEqualTo(Money.of("1000"));
        assertThat(bucket.charges()).containsExactlyInAnyOrder(
                new Charge(ChargeSide.ACQUISITION, "BROKERAGE", Money.of("5")),
                new Charge(ChargeSide.ACQUISITION, "STT", Money.ZERO),
                new Charge(ChargeSide.TRANSFER, "BROKERAGE", Money.of("7")),
                new Charge(ChargeSide.TRANSFER, "MISC", Money.of("10")));
    }

    @Test
    void inputFor_whenTheBucketNetsToNothing_stillPassesIt() {
        // Given — sold for what it cost, with no charge: no gain, but not nothing (W-162a C2a)
        CapitalGainsBucket evens = new CapitalGainsBucket(AssetType.EQUITY, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), SttEvidence.PAID,
                SttEvidence.PAID, TradeVenue.UNRECORDED, TradeVenue.UNRECORDED, Acquisition.of(null), ACQUIRED_ON,
                TRANSFERRED_ON, Optional.empty(), Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), new CapitalGainsAmounts(100, 100, SideCharges.NONE, SideCharges.NONE), Optional.empty(), AcquisitionDateBound.EXACT, PreviousOwnerAcquisition.UNSTATED);

        // When
        CapitalGainsInput.Bucket bucket = onlyBucketOf(evens);

        // Then
        assertThat(bucket.consideration()).isEqualTo(Money.of("100"));
        assertThat(bucket.cost()).isEqualTo(Money.of("100"));
    }

    @Test
    void inputFor_whenABucketIsNil_leavesItOut() {
        // When
        CapitalGainsInput input = inputOf(bucket(AssetType.BOND, SttEvidence.NOT_PAID, SttEvidence.NOT_PAID, 0));

        // Then
        assertThat(input.buckets()).isEmpty();
    }

    /**
     * Whatever the asset, the bucket is passed with its facts: whether the head takes a bond, an intraday or derivative
     * sale or a deposit is the engine's rows' to decide, not this class's (W-160a, D-363).
     */
    @ParameterizedTest(name = "{0}")
    @EnumSource(value = AssetType.class, names = {"BOND", "EQUITY", "FD"})
    void inputFor_whateverTheAsset_passesTheBucketWithItsFacts(AssetType assetType) {
        // When
        CapitalGainsInput.Bucket passed = onlyBucketOf(bucket(assetType, SttEvidence.NOT_PAID, SttEvidence.NOT_PAID,
                900));

        // Then
        assertThat(passed.facts().assetKind()).isEqualTo(assetType.name());
    }

    @Test
    void inputFor_whenTheBucketRecordsItsVenues_passesThemThrough() {
        // When — bought on BSE for delivery, sold on NSE intraday; the segment as its name (D-298)
        CapitalGainsBucket recorded = new CapitalGainsBucket(AssetType.EQUITY,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), SttEvidence.UNKNOWN, SttEvidence.UNKNOWN,
                new TradeVenue(Optional.of("BSE"), Optional.of(TradeSegment.DELIVERY)),
                new TradeVenue(Optional.of("NSE"), Optional.of(TradeSegment.INTRADAY)), Acquisition.of(null),
                ACQUIRED_ON, TRANSFERRED_ON, Optional.empty(), Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), amounts(10), Optional.empty(), AcquisitionDateBound.EXACT, PreviousOwnerAcquisition.UNSTATED);
        CapitalGainsInput.Bucket bucket = onlyBucketOf(recorded);

        // Then
        assertThat(bucket.facts().acquisitionVenue()).isEqualTo(new SideVenue(Optional.of("BSE"),
                Optional.of("DELIVERY")));
        assertThat(bucket.facts().transferVenue()).isEqualTo(new SideVenue(Optional.of("NSE"),
                Optional.of("INTRADAY")));
    }

    @Test
    void inputFor_whenTheBucketRecordsAMaturity_passesItThrough() {
        // When -- a sovereign gold bond's lots, maturing on 1-6-2026 (W-437b, D-1086)
        CapitalGainsBucket recorded = new CapitalGainsBucket(AssetType.GOLD_BOND, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), SttEvidence.UNKNOWN,
                SttEvidence.UNKNOWN, TradeVenue.UNRECORDED, TradeVenue.UNRECORDED, Acquisition.of(null), ACQUIRED_ON,
                TRANSFERRED_ON, Optional.of(LocalDate.of(2026, 6, 1)), Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), amounts(10), Optional.empty(), AcquisitionDateBound.EXACT, PreviousOwnerAcquisition.UNSTATED);
        CapitalGainsInput.Bucket bucket = onlyBucketOf(recorded);

        // Then
        assertThat(bucket.facts().maturesOn()).contains(LocalDate.of(2026, 6, 1));
    }

    @Test
    void inputFor_whenABondIsSold_passesItsFactsAsCountsOfOneOrNone() {
        // When -- a listed bond that is not market-linked (W-437c, D-1088)
        CapitalGainsBucket bond = new CapitalGainsBucket(AssetType.BOND, Optional.empty(), Optional.of(new BondFacts(true, false)), Optional.empty(), Optional.empty(),
                SttEvidence.UNKNOWN, SttEvidence.UNKNOWN, TradeVenue.UNRECORDED, TradeVenue.UNRECORDED, Acquisition.of(null),
                ACQUIRED_ON, TRANSFERRED_ON, Optional.empty(), Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), amounts(10), Optional.empty(), AcquisitionDateBound.EXACT, PreviousOwnerAcquisition.UNSTATED);
        CapitalGainsInput.Bucket bucket = onlyBucketOf(bond);

        // Then
        assertThat(bucket.facts().counts()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "capitalgains.bond.listed", 1L, "capitalgains.bond.marketlinked", 0L));
    }

    @Test
    void inputFor_whenAFundIsSold_passesItsSharesAsCountsInBasisPoints() {
        // Given — W-437a: a fund's shares reach the rule data as facts; which class they make is decided there
        CapitalGainsBucket fund = new CapitalGainsBucket(AssetType.MUTUAL_FUND, Optional.of(new FundShares(9_650, 120, 0, 0, 0)),
                Optional.empty(), Optional.empty(), Optional.empty(), SttEvidence.PAID, SttEvidence.PAID, TradeVenue.UNRECORDED, TradeVenue.UNRECORDED, Acquisition.of(null), ACQUIRED_ON,
                TRANSFERRED_ON, Optional.empty(), Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), amounts(500), Optional.empty(), AcquisitionDateBound.EXACT, PreviousOwnerAcquisition.UNSTATED);
        when(capitalGainsSummaryService.summaryFor(eq(EMAIL), anyString(), any(), any()))
                .thenReturn(new CapitalGainsSummary(EMAIL, "2025-2026", List.of(fund), AS_OF, "trade_outcomes:x"));

        // When
        BucketFacts facts = adapter.inputFor(EMAIL, TradeHolders.PORTFOLIO_HOLDER, YEAR).buckets().getFirst().facts();

        // Then
        assertThat(facts.counts()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "capitalgains.fund.equity.listed", 9_650L, "capitalgains.fund.debt", 120L, "capitalgains.fund.etf.units", 0L,
                "capitalgains.fund.etf.equity.listed", 0L, "capitalgains.fund.debtfund.units", 0L));
    }

    @Test
    void inputFor_whenAnEquityShareIsSold_passesNoCounts() {
        // Given
        when(capitalGainsSummaryService.summaryFor(eq(EMAIL), anyString(), any(), any())).thenReturn(new CapitalGainsSummary(EMAIL, "2025-2026",
                List.of(bucket(AssetType.EQUITY, SttEvidence.PAID, SttEvidence.PAID, 500)), AS_OF, "trade_outcomes:x"));

        // When / Then
        assertThat(adapter.inputFor(EMAIL, TradeHolders.PORTFOLIO_HOLDER, YEAR).buckets().getFirst().facts().counts()).isEmpty();
    }

    @Test
    void inputFor_whenBucketHasBoundedAcquisitionDate_mapsBoundToEngineBucketFacts() {
        // Given — W-597 C1: ON_OR_BEFORE bound passes through the adapter to BucketFacts
        CapitalGainsBucket bounded = new CapitalGainsBucket(AssetType.EQUITY, Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), SttEvidence.PAID, SttEvidence.PAID, TradeVenue.UNRECORDED, TradeVenue.UNRECORDED,
                Acquisition.of(null), ACQUIRED_ON, TRANSFERRED_ON, Optional.empty(), Optional.empty(), Optional.empty(),
                List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), amounts(1000.0),
                Optional.empty(), AcquisitionDateBound.ON_OR_BEFORE, PreviousOwnerAcquisition.UNSTATED);

        // When
        CapitalGainsInput.Bucket mapped = onlyBucketOf(bounded);

        // Then
        assertThat(mapped.facts().acquiredOnBound()).isEqualTo(CapitalGainsInput.DateBound.ON_OR_BEFORE);
    }

    @Test
    void inputFor_whenBucketCarriesBusinessTrustKind_publishesBusinessTrustAssetKind() {
        // Given — W-600 C2: a registered REIT/InvIT unit publishes capitalgains.asset = BUSINESS_TRUST
        CapitalGainsBucket trust = new CapitalGainsBucket(AssetType.EQUITY, Optional.empty(), Optional.empty(),
                Optional.of(InstrumentKind.REIT), Optional.empty(), SttEvidence.NOT_PAID, SttEvidence.PAID,
                TradeVenue.UNRECORDED, TradeVenue.UNRECORDED, Acquisition.of(null), ACQUIRED_ON, TRANSFERRED_ON,
                Optional.empty(), Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), amounts(3500.0), Optional.empty(), AcquisitionDateBound.EXACT,
                PreviousOwnerAcquisition.UNSTATED);

        // When
        CapitalGainsInput.Bucket mapped = onlyBucketOf(trust);

        // Then
        assertThat(mapped.facts().assetKind()).isEqualTo("BUSINESS_TRUST");
    }

    @Test
    void inputFor_whenSummaryHasGiftsMade_mapsThemToCapitalGainsInput() {
        // Given — W-581 C2
        LocalDate giftDate = LocalDate.of(2025, 6, 1);
        CapitalGainsSummary summary = new CapitalGainsSummary(EMAIL, "2025-2026", List.of(), AS_OF, "trade_outcomes:g",
                Map.of(), List.of(new CapitalGainsGift(AssetType.EQUITY, AcquisitionMode.ESOP, 10.0, giftDate)), List.of());
        when(capitalGainsSummaryService.summaryFor(eq(EMAIL), anyString(), any(), any())).thenReturn(summary);

        // When
        CapitalGainsInput input = adapter.inputFor(EMAIL, TradeHolders.PORTFOLIO_HOLDER, TaxYearId.of(2025));

        // Then
        assertThat(input.giftsMade()).containsExactly(
                new CapitalGainsInput.GiftMade("EQUITY", "ESOP", 10.0, giftDate));
    }
}
