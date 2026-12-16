package com.thiru.wealthlens.portfolio.service.rebuild;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.brokercharges.service.UserChargeService;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.corporate.repository.CorporateActionLegRepository;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.CustodyTransferLotRepository;
import com.thiru.wealthlens.portfolio.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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

    private void givenTrades(TransactionEntity... trades) {
        when(transactionRepository.findRecordedInTradeOrder(EMAIL)).thenReturn(List.of(trades));
    }

    @Test
    void familyOf_whenBuybackSaleIsRecorded_replaysItWithoutAnActionLedger() {
        // Given
        TransactionEntity buy = trade("buy", TransactionType.BUY, BUY_DATE);
        TransactionEntity sale = buybackSale();
        givenTrades(buy, sale);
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
        givenTrades(trade("buy", TransactionType.BUY, BUY_DATE), sale);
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
        givenTrades(trade("buy", TransactionType.BUY, BUY_DATE), sale);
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
        givenTrades(trade("buy", TransactionType.BUY, BUY_DATE), sale);

        // When
        var family = dryRun.familyOf(EMAIL, KEY).orElseThrow();

        // Then
        assertThat(family.notReplayed()).isPresent();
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
