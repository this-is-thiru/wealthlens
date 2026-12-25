package com.thiru.wealthlens.portfolio.trade.service.intake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TenderPairOrderTest {

    private static final LocalDate WINDOW_OPENS = LocalDate.of(2024, 3, 6);
    private static final LocalDate WINDOW_SETTLES = LocalDate.of(2024, 3, 20);
    private static final LocalDateTime TENDER_TIME = LocalDateTime.of(2024, 3, 19, 0, 0);
    private static final LocalDateTime EARLIER = LocalDateTime.of(2024, 3, 18, 9, 0);
    private static final LocalDateTime LATER = LocalDateTime.of(2024, 3, 19, 11, 0);

    @Mock
    private CorporateActionRepository corporateActionRepository;

    private TenderPairOrder order;

    @BeforeEach
    void setUp() {
        order = new TenderPairOrder(new ImportFileReads(corporateActionRepository));
    }

    @Test
    void actions_whenAnImportFails_readsAgainAfterTheFile() {
        // Given
        ImportFileReads reads = new ImportFileReads(corporateActionRepository);
        List<CorporateActionType> types = CorporateActionType.TENDER_ACTIONS;

        // When
        assertThatThrownBy(() -> reads.during(() -> {
            reads.actions("ACME", types);
            reads.actions("ACME", types);
            throw new IllegalArgumentException("A row was refused");
        })).isInstanceOf(IllegalArgumentException.class);
        reads.actions("ACME", types);

        // Then
        verify(corporateActionRepository, times(1)).findByStockCodeIn(List.of("ACME"));
        verify(corporateActionRepository, times(1)).findByStockCodeAndTypeIn("ACME", types);
    }

    @Test
    void actions_whenTheFilesStocksWereReadAtOnce_answersEachStocksOwnOfTheTypesAskedFor() {
        // Given — a buyback of ACME, a split of BETA; GAMMA has none
        ImportFileReads reads = new ImportFileReads(corporateActionRepository);
        CorporateActionEntity buyback = action("ACME", CorporateActionType.BUYBACK);
        CorporateActionEntity split = action("BETA", CorporateActionType.STOCK_SPLIT);
        when(corporateActionRepository.findByStockCodeIn(Set.of("ACME", "BETA", "GAMMA"))).thenReturn(List.of(split, buyback));

        // When / Then
        reads.during(() -> {
            reads.readActionsOf(Set.of("ACME", "BETA", "GAMMA"));
            assertThat(reads.actions("ACME", CorporateActionType.TENDER_ACTIONS)).containsExactly(buyback);
            assertThat(reads.actions("BETA", CorporateActionType.TENDER_ACTIONS)).isEmpty();
            assertThat(reads.actions("BETA", CorporateActionType.FILTERABLE_CORPORATE_ACTIONS)).containsExactly(split);
            assertThat(reads.actions("GAMMA", CorporateActionType.FILTERABLE_CORPORATE_ACTIONS)).isEmpty();
            return "read";
        });
        verifyNoMoreInteractions(corporateActionRepository);
    }

    private static CorporateActionEntity action(String stockCode, CorporateActionType type) {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setStockCode(stockCode);
        action.setType(type);
        return action;
    }

    @Test
    void order_whenTheSaleIsListedBeforeTheBuy_keepsExecutionOrder() {
        storeBuyback();

        List<Integer> result = order.order(List.of(
                request("ACME", TransactionType.SELL, TENDER_TIME, 1, 100),
                request("ACME", TransactionType.BUY, TENDER_TIME, 1, 100)));

        assertThat(result).containsExactly(0, 1);
    }

    @Test
    void order_whenTheBuyIsListedBeforeTheSaleInsideAWindow_putsTheSaleFirst() {
        storeBuyback();

        List<Integer> result = order.order(List.of(
                request("ACME", TransactionType.BUY, TENDER_TIME, 1, 100),
                request("ACME", TransactionType.SELL, TENDER_TIME, 1, 100)));

        assertThat(result).containsExactly(1, 0);
    }

    @Test
    void order_whenRowsSitAroundABuyBeforeSellPair_keepsTheOthersInPlace() {
        storeBuyback();

        List<Integer> result = order.order(List.of(
                request("OTHER", TransactionType.BUY, EARLIER, 1, 50),
                request("ACME", TransactionType.BUY, TENDER_TIME, 1, 100),
                request("ACME", TransactionType.SELL, TENDER_TIME, 1, 100),
                request("OTHER", TransactionType.BUY, LATER, 1, 50)));

        assertThat(result).containsExactly(0, 2, 1, 3);
    }

    @Test
    void order_whenTwoBuysPrecedeOneSale_keepsTheBuysOrderAfterTheSale() {
        storeBuyback();

        List<Integer> result = order.order(List.of(
                request("ACME", TransactionType.BUY, TENDER_TIME, 1, 100),
                request("ACME", TransactionType.BUY, TENDER_TIME, 1, 100),
                request("ACME", TransactionType.SELL, TENDER_TIME, 1, 100)));

        assertThat(result).containsExactly(2, 0, 1);
    }

    @Test
    void order_whenTwoPairsShareAKeyAndDay_pairsEachSaleWithOneBuy() {
        storeBuyback();

        List<Integer> result = order.order(List.of(
                request("ACME", TransactionType.BUY, TENDER_TIME, 1, 100),
                request("ACME", TransactionType.BUY, TENDER_TIME, 1, 100),
                request("ACME", TransactionType.SELL, TENDER_TIME, 1, 100),
                request("ACME", TransactionType.SELL, TENDER_TIME, 1, 100)));

        assertThat(result).containsExactly(2, 0, 3, 1);
    }

    @Test
    void order_whenTheSaleIsOutsideTheWindow_keepsTheOrder() {
        storeBuyback();
        LocalDateTime before = LocalDateTime.of(2024, 3, 5, 0, 0);
        LocalDateTime after = LocalDateTime.of(2024, 3, 21, 0, 0);

        assertThat(order.order(List.of(
                request("ACME", TransactionType.BUY, before, 1, 100),
                request("ACME", TransactionType.SELL, before, 1, 100)))).containsExactly(0, 1);
        assertThat(order.order(List.of(
                request("ACME", TransactionType.BUY, after, 1, 100),
                request("ACME", TransactionType.SELL, after, 1, 100)))).containsExactly(0, 1);
    }

    @Test
    void order_whenTheActionHasNoWindow_keepsTheOrder() {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setStockCode("ACME");
        action.setType(CorporateActionType.BUYBACK);
        when(corporateActionRepository.findByStockCodeAndTypeIn(eq("ACME"), eq(CorporateActionType.TENDER_ACTIONS)))
                .thenReturn(List.of(action));

        List<Integer> result = order.order(List.of(
                request("ACME", TransactionType.BUY, TENDER_TIME, 1, 100),
                request("ACME", TransactionType.SELL, TENDER_TIME, 1, 100)));

        assertThat(result).containsExactly(0, 1);
    }

    @Test
    void order_whenTheOppositeRowDiffers_keepsTheOrder() {
        storeBuyback();
        AssetRequest sell = request("ACME", TransactionType.SELL, TENDER_TIME, 1, 100);

        assertUnpaired(sell, request("OTHER", TransactionType.BUY, TENDER_TIME, 1, 100));
        AssetRequest otherBroker = request("ACME", TransactionType.BUY, TENDER_TIME, 1, 100);
        otherBroker.setBrokerName(BrokerName.UPSTOX);
        assertUnpaired(sell, otherBroker);
        AssetRequest otherHolder = request("ACME", TransactionType.BUY, TENDER_TIME, 1, 100);
        otherHolder.setAccountHolderId("another-holder");
        assertUnpaired(sell, otherHolder);
        AssetRequest otherDate = request("ACME", TransactionType.BUY, TENDER_TIME, 1, 100);
        otherDate.setTransactionDate(LocalDate.of(2024, 3, 18));
        assertUnpaired(sell, otherDate);
        assertUnpaired(sell, request("ACME", TransactionType.BUY, TENDER_TIME, 2, 100));
        assertUnpaired(sell, request("ACME", TransactionType.BUY, TENDER_TIME, 1, 100.01));
    }

    @Test
    void order_whenOnlyOneLegIsInTheFile_keepsItInPlace() {
        storeBuyback();

        assertThat(order.order(List.of(request("ACME", TransactionType.BUY, TENDER_TIME, 1, 100))))
                .containsExactly(0);
        assertThat(order.order(List.of(request("ACME", TransactionType.SELL, TENDER_TIME, 1, 100))))
                .containsExactly(0);
    }

    private void assertUnpaired(AssetRequest sell, AssetRequest buy) {
        assertThat(order.order(List.of(buy, sell))).containsExactly(0, 1);
    }

    private void storeBuyback() {
        CorporateActionEntity action = new CorporateActionEntity();
        action.setStockCode("ACME");
        action.setType(CorporateActionType.BUYBACK);
        action.setWindowOpens(WINDOW_OPENS);
        action.setWindowSettles(WINDOW_SETTLES);
        lenient().when(corporateActionRepository.findByStockCodeAndTypeIn(eq("ACME"), eq(CorporateActionType.TENDER_ACTIONS)))
                .thenReturn(List.of(action));
    }

    private static AssetRequest request(String stockCode, TransactionType type, LocalDateTime executedAt,
                                        double quantity, double price) {
        AssetRequest request = new AssetRequest();
        request.setStockCode(stockCode);
        request.setBrokerName(BrokerName.ZERODHA);
        request.setAccountHolderId("holder-one");
        request.setTransactionType(type);
        request.setTransactionDate(executedAt.toLocalDate());
        request.setOrderExecutionDateTime(executedAt);
        request.setQuantity(quantity);
        request.setPrice(price);
        return request;
    }
}
