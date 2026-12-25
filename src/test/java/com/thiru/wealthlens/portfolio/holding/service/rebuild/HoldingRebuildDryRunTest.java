package com.thiru.wealthlens.portfolio.holding.service.rebuild;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionLegRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingDifference;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferLotEntity;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferLotRepository;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.CoveredPeriods;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuildDryRun.ActionHistory;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuildDryRun.FamilyReplay;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

@ExtendWith(MockitoExtension.class)
class HoldingRebuildDryRunTest {

    private static final String EMAIL = "user@example.com";
    private static final HoldingKey KEY = new HoldingKey(EMAIL, "INFY", BrokerName.ZERODHA, "holder");
    private static final LocalDate BUY_DATE = LocalDate.of(2024, 1, 1);
    private static final LocalDate SELL_DATE = LocalDate.of(2024, 2, 1);

    @Mock private TransactionRepository transactionRepository;
    @Mock private PortfolioRepository portfolioRepository;
    @Mock private TradeOutcomeRepository tradeOutcomeRepository;
    @Mock private SecurityMovementRepository securityMovementRepository;
    @Mock private CustodyTransferRepository custodyTransferRepository;
    @Mock private CustodyTransferLotRepository custodyTransferLotRepository;
    @Mock private UserChargeService userChargeService;
    @Mock private AppliedCorporateActionRepository appliedCorporateActionRepository;
    @Mock private CorporateActionRepository corporateActionRepository;
    @Mock private CorporateActionLegRepository corporateActionLegRepository;
    @Mock
    private CoveredPeriods coveredPeriods;

    @InjectMocks private HoldingRebuildDryRun dryRun;

    private static TransactionEntity trade(String id, TransactionType type, LocalDate date) {
        TransactionEntity trade = new TransactionEntity();
        trade.setId(id);
        trade.setEmail(EMAIL);
        trade.setStockCode("INFY");
        trade.setBrokerName(BrokerName.ZERODHA);
        trade.setAccountHolderId("holder");
        trade.setAssetType(AssetType.EQUITY);
        trade.setSegment(TradeSegment.DELIVERY);
        trade.setTransactionType(type);
        trade.setTransactionDate(date);
        trade.setQuantity(4.0);
        trade.setPrice(type == TransactionType.BUY ? 100.0 : 150.0);
        trade.setTradeFlow(TradeFlow.V2);
        return trade;
    }

    private static TransactionEntity buybackSale() {
        TransactionEntity sale = trade("sale", TransactionType.SELL, SELL_DATE);
        sale.setCorporateActionType(CorporateActionType.BUYBACK);
        CorporateActionEntity copy = new CorporateActionEntity();
        copy.setType(CorporateActionType.BUYBACK);
        sale.setCorporateActions(List.of(copy));
        return sale;
    }

    private void givenScopedTrades(TransactionEntity... trades) {
        when(transactionRepository.findRecordedInTradeOrder(EMAIL, Set.of("INFY"))).thenReturn(List.of(trades));
    }

    private void givenTrades(TransactionEntity... trades) {
        when(transactionRepository.findRecordedInTradeOrder(EMAIL)).thenReturn(List.of(trades));
    }

    @Test
    void differences_whenTheUserHasSeveralHoldings_readsTheirGapsOnce() {
        // Given
        TransactionEntity other = trade("other", TransactionType.BUY, BUY_DATE);
        other.setStockCode("TCS");
        givenTrades(trade("buy", TransactionType.BUY, BUY_DATE), other);
        when(userChargeService.findForTransactions(eq(EMAIL), any())).thenReturn(Map.of());

        // When
        var differences = dryRun.differences(UserMail.from(EMAIL), PageRequest.of(0, 50));

        // Then — each of the two bought holdings lacks its stored lot
        assertThat(differences.map(HoldingDifference::stockCode)).contains("INFY", "TCS");
        verify(coveredPeriods).blockingGaps(EMAIL);
        verifyNoMoreInteractions(coveredPeriods);
    }

    @Test
    void familyOf_whenBuybackSaleIsRecorded_replaysItWithoutAnActionLedger() {
        // Given
        TransactionEntity buy = trade("buy", TransactionType.BUY, BUY_DATE);
        TransactionEntity sale = buybackSale();
        givenScopedTrades(buy, sale);
        when(userChargeService.findForTransactions(eq(EMAIL), any())).thenReturn(Map.of());

        // When
        var family = dryRun.familyOf(EMAIL, KEY).orElseThrow();

        // Then — 4 shares bought at 100, sold at 150; the sale's action copy stays intact
        assertThat(family.notReplayed()).isEmpty();
        assertThat(family.hasV1OrFlowlessTrade()).isFalse();
        assertThat(family.replayed().rowsBySale()).containsKey("sale");
        assertThat(family.replayed().rowsBySale().get("sale")).singleElement()
                .satisfies(row -> assertThat(row.getSourceSellTransactionId()).isEqualTo("sale"));
        assertThat(sale.getCorporateActions()).singleElement().satisfies(action ->
                assertThat(action.getType()).isEqualTo(CorporateActionType.BUYBACK));
    }

    @Test
    void familyOf_whenBuybackSaleIsFlowless_marksItAsUnsafeToRebuild() {
        // Given
        TransactionEntity sale = buybackSale();
        sale.setTradeFlow(null);
        givenScopedTrades(trade("buy", TransactionType.BUY, BUY_DATE), sale);
        when(userChargeService.findForTransactions(eq(EMAIL), any())).thenReturn(Map.of());

        // When
        var family = dryRun.familyOf(EMAIL, KEY).orElseThrow();

        // Then
        assertThat(family.hasV1OrFlowlessTrade()).isTrue();
        assertThat(HoldingRebuild.refusalOf(family)).isPresent();
    }

    @Test
    void familyOf_whenBuybackSaleUsesV1_refusesRebuild() {
        // Given
        TransactionEntity sale = buybackSale();
        sale.setTradeFlow(TradeFlow.V1);
        givenScopedTrades(trade("buy", TransactionType.BUY, BUY_DATE), sale);
        when(userChargeService.findForTransactions(eq(EMAIL), any())).thenReturn(Map.of());

        // When
        var family = dryRun.familyOf(EMAIL, KEY).orElseThrow();

        // Then
        assertThat(family.hasV1OrFlowlessTrade()).isTrue();
        assertThat(HoldingRebuild.refusalOf(family)).isPresent();
    }

    @Test
    void familyOf_whenBuybackSaleAlsoCopiesAnUnrecordedBonus_keepsTheRefusal() {
        // Given
        TransactionEntity sale = buybackSale();
        CorporateActionEntity unknown = new CorporateActionEntity();
        unknown.setType(CorporateActionType.BONUS);
        sale.setCorporateActions(List.of(sale.getCorporateActions().getFirst(), unknown));
        givenScopedTrades(trade("buy", TransactionType.BUY, BUY_DATE), sale);

        // When
        var family = dryRun.familyOf(EMAIL, KEY).orElseThrow();

        // Then
        assertThat(family.notReplayed()).isPresent();
    }

    @Test
    void preview_whenTheHoldingHasACustodyTransfer_keepsItAfterAddingAnAction() {
        // Given — 10 bought 1 Jan, 6 moved on 1 Feb (source lot keeps 4 stored), preview a 1:1 split on 1 Mar
        TransactionEntity buy = trade("buy-1", TransactionType.BUY, BUY_DATE);
        buy.setQuantity(10.0);
        HoldingEntries entries = entriesWithOutwardTransfer(buy);
        FamilyReplay current = new FamilyReplay(Set.of(KEY), Optional.empty(),
                new ReplayedHolding(List.of(), Map.of(), Map.of()), List.of(storedSourceLot()), List.of(), List.of(),
                false, true);
        CorporateActionEntity split = splitAction();
        ActionHistory history = new ActionHistory(KEY, current, entries);

        // When
        FamilyReplay preview = history.preview(split, List.of(), List.of());

        // Then — the transfer still debits the 6 moved, so the source matches the stored 4
        assertThat(preview.replayed().lots()).singleElement()
                .satisfies(lot -> assertThat(lot.getQuantity()).isEqualTo(4.0));
        assertThat(preview.differences()).isEmpty();
    }

    private static HoldingEntries entriesWithOutwardTransfer(TransactionEntity buy) {
        CustodyTransferEntity transfer = new CustodyTransferEntity();
        transfer.setId("transfer-1");
        transfer.setEmail(EMAIL);
        transfer.setAccountHolderId("holder");
        transfer.setFromBroker(BrokerName.ZERODHA);
        transfer.setToBroker(BrokerName.UPSTOX);
        transfer.setAssetType(AssetType.EQUITY);
        transfer.setStockCode("INFY");
        transfer.setStockName("Infosys");
        transfer.setIsin("INE009A01021");
        transfer.setQuantity(6.0);
        transfer.setTransferDate(LocalDate.of(2024, 2, 1));
        transfer.setDpCharge(0.0);
        transfer.setVoided(false);
        CustodyTransferLotEntity link = new CustodyTransferLotEntity();
        link.setId("link-1");
        link.setTransferId("transfer-1");
        link.setSourceLotId("buy-1");
        link.setDestinationLotId("dest-1");
        link.setMovedQuantity(6.0);
        link.setOriginalAcquisitionDate(BUY_DATE);
        link.setUnitCost(100.0);
        link.setAllocatedBrokerCharges(0.0);
        link.setAllocatedMiscCharges(0.0);
        return new HoldingEntries(List.of(buy), Map.of(), List.of(), List.of(),
                List.of(new HoldingEntries.CustodyTransferEntry(transfer, List.of(link), true)));
    }

    private static AssetEntity storedSourceLot() {
        AssetEntity stored = new AssetEntity();
        stored.setId("lot-random");
        stored.setEmail(EMAIL);
        stored.setStockCode("INFY");
        stored.setStockName("Infosys");
        stored.setIsin("INE009A01021");
        stored.setBrokerName(BrokerName.ZERODHA);
        stored.setAccountHolderId("holder");
        stored.setAssetType(AssetType.EQUITY);
        stored.setSegment(TradeSegment.DELIVERY);
        stored.setQuantity(4.0);
        stored.setPrice(100.0);
        stored.setTransactionDate(BUY_DATE);
        stored.setBrokerCharges(0.0);
        stored.setMiscCharges(0.0);
        stored.setBuyTransactionIds(List.of("buy-1"));
        return stored;
    }

    private static CorporateActionEntity splitAction() {
        CorporateActionEntity split = new CorporateActionEntity();
        split.setId("split-1");
        split.setStockCode("INFY");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setRatio("1:1");
        split.setRecordDate(LocalDate.of(2024, 3, 1));
        split.setExDate(LocalDate.of(2024, 3, 1));
        return split;
    }

    @Test
    void actionHistories_whenBuybackSaleFollowsAnAction_detectsInterveningTrade() {
        // Given
        givenTrades(trade("buy", TransactionType.BUY, BUY_DATE), buybackSale());
        when(userChargeService.findForTransactions(eq(EMAIL), any())).thenReturn(Map.of());

        // When
        var history = dryRun.actionHistories(EMAIL, List.of(KEY)).getFirst();

        // Then
        assertThat(history.hasInterveningTrades(BUY_DATE.plusDays(1))).isTrue();
    }
}
