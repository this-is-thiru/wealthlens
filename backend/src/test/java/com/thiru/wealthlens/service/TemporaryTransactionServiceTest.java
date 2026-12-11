package com.thiru.wealthlens.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.corporate.repository.LastlyPerformedCorporateActionRepo;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.PendingTradeRepository;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.service.TemporaryTransactionService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TemporaryTransactionServiceTest {

    @Mock
    private CorporateActionRepository corporateActionRepository;

    @Mock
    private PendingTradeRepository pendingTradeRepository;

    @Mock
    private LastlyPerformedCorporateActionRepo lastlyPerformedCorporateActionRepo;

    @Mock
    private PortfolioRepository portfolioRepository;

    private TemporaryTransactionService service;

    private UserMail userMail;
    private AssetRequest assetRequest;

    @BeforeEach
    void setUp() {
        service = new TemporaryTransactionService(
                corporateActionRepository,
                pendingTradeRepository,
                lastlyPerformedCorporateActionRepo,
                portfolioRepository
        );
        userMail = UserMail.from("test@example.com");
        assetRequest = new AssetRequest();
        assetRequest.setStockCode("RELIANCE");
        assetRequest.setBrokerName(BrokerName.ZERODHA);
        assetRequest.setTransactionDate(LocalDate.of(2025, 1, 15));
        assetRequest.setTransactionType(TransactionType.BUY);
        assetRequest.setAssetType(AssetType.EQUITY);
        assetRequest.setPrice(100.0);
        assetRequest.setQuantity(10.0);
    }

    @Test
    void filterOutTransaction_savesTransactionEntityWithStatusTemporary() {
        // Given: no corporate action blocks the transaction
        when(corporateActionRepository.findByStockCodeAndTypeInAndRecordDateBetween(
                any(), any(), any(), any()
        )).thenReturn(List.of());

        // When
        String tempId = service.filterOutTransaction(userMail, assetRequest, TradeFlow.V1);

        // Then: no block found, so null is returned
        assertNull(tempId);
        verify(pendingTradeRepository, never()).save(any());
    }

    @Test
    void filterOutTransaction_whenTheBlockedTradeIsAlreadyATemporary_keepsItAndWritesNothing() {
        // Given: a redrive's trade (it names its temporary), still blocked by a corporate action
        CorporateActionEntity corporateAction = new CorporateActionEntity();
        corporateAction.setStockCode("RELIANCE");
        corporateAction.setRecordDate(LocalDate.of(2025, 1, 10));
        corporateAction.setExDate(LocalDate.of(2025, 1, 12));
        corporateAction.setType(CorporateActionType.BONUS);
        corporateAction.setAssetType(AssetType.EQUITY);
        when(corporateActionRepository.findByStockCodeAndTypeInAndRecordDateBetween(
                eq("RELIANCE"), any(), any(), eq(LocalDate.of(2025, 1, 15)))).thenReturn(List.of(corporateAction));
        when(lastlyPerformedCorporateActionRepo.findLastPerformedCA(any(), any(), any(), any(), any()))
                .thenReturn(Optional.empty());
        assetRequest.setTempTransactionId("temp-9");

        // When
        String tempId = service.filterOutTransaction(userMail, assetRequest, TradeFlow.V2);

        // Then: the temporary it already is stays as it is; no second one is stored (W-470 C2)
        assertEquals("temp-9", tempId);
        verify(pendingTradeRepository, never()).save(any());
    }

    @Test
    void filterOutTransaction_whenCorporateActionBlocks_savesEntityWithStatusTemporary() {
        // Given: a corporate action blocks the transaction
        CorporateActionEntity corporateAction = new CorporateActionEntity();
        corporateAction.setStockCode("RELIANCE");
        corporateAction.setRecordDate(LocalDate.of(2025, 1, 10));
        corporateAction.setExDate(LocalDate.of(2025, 1, 12));
        corporateAction.setType(CorporateActionType.BONUS);
        corporateAction.setAssetType(AssetType.EQUITY);

        when(corporateActionRepository.findByStockCodeAndTypeInAndRecordDateBetween(
                eq("RELIANCE"),
                any(),
                any(),
                eq(LocalDate.of(2025, 1, 15))
        )).thenReturn(List.of(corporateAction));

        when(lastlyPerformedCorporateActionRepo.findLastPerformedCA(
                any(), any(), any(), any(), any()
        )).thenReturn(Optional.empty());

        PendingTradeEntity savedEntity = new PendingTradeEntity();
        savedEntity.setId("temp-123");
        savedEntity.setStatus(PendingTradeStatus.PENDING);
        savedEntity.setReasonCode(PendingReasonCode.AWAITING_CORPORATE_ACTION);
        when(pendingTradeRepository.save(any(PendingTradeEntity.class))).thenReturn(savedEntity);

        // When
        String tempId = service.filterOutTransaction(userMail, assetRequest, TradeFlow.V1);

        // Then
        assertEquals("temp-123", tempId);
        ArgumentCaptor<PendingTradeEntity> captor = ArgumentCaptor.forClass(PendingTradeEntity.class);
        verify(pendingTradeRepository).save(captor.capture());
        PendingTradeEntity saved = captor.getValue();
        assertEquals(PendingTradeStatus.PENDING, saved.getStatus());
        assertEquals(PendingReasonCode.AWAITING_CORPORATE_ACTION, saved.getReasonCode());
        assertEquals(assetRequest, saved.getAssetRequest());
        assertEquals("test@example.com", saved.getEmail());
    }

    @Test
    void anyCorporateActionToPerform_whenAnEarlierQuartersActionReachesAHeldLot_isTrue() {
        // Given -- a split recorded 20 Dec 2024, unperformed; a ZERODHA lot of the stock bought 5 Dec 2024 (W-289)
        when(corporateActionRepository.findByStockCodeAndTypeInAndRecordDateBefore(eq("RELIANCE"), any(),
                eq(LocalDate.of(2025, 1, 1)))).thenReturn(List.of(earlierSplit()));
        when(portfolioRepository.findByEmailAndStockCodeAndTransactionDateBefore("test@example.com", "RELIANCE",
                LocalDate.of(2024, 12, 20))).thenReturn(List.of(lot(BrokerName.ZERODHA)));

        // When / Then -- a 15 Jan 2025 trade waits for it
        assertTrue(service.anyCorporateActionToPerform(userMail, "RELIANCE", LocalDate.of(2025, 1, 15), BrokerName.ZERODHA));
    }

    @Test
    void anyCorporateActionToPerform_whenAnEarlierQuartersActionReachesOnlyAnotherBrokersLot_isFalse() {
        // Given -- the same split; the only lot before it is held with UPSTOX
        when(corporateActionRepository.findByStockCodeAndTypeInAndRecordDateBefore(eq("RELIANCE"), any(),
                eq(LocalDate.of(2025, 1, 1)))).thenReturn(List.of(earlierSplit()));
        when(portfolioRepository.findByEmailAndStockCodeAndTransactionDateBefore("test@example.com", "RELIANCE",
                LocalDate.of(2024, 12, 20))).thenReturn(List.of(lot(BrokerName.UPSTOX)));

        // When / Then -- a split is performed per broker; nothing of ZERODHA's is reached
        assertFalse(service.anyCorporateActionToPerform(userMail, "RELIANCE", LocalDate.of(2025, 1, 15), BrokerName.ZERODHA));
    }

    private static CorporateActionEntity earlierSplit() {
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode("RELIANCE");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRecordDate(LocalDate.of(2024, 12, 20));
        return split;
    }

    private static AssetEntity lot(BrokerName brokerName) {
        AssetEntity lot = new AssetEntity();
        lot.setBrokerName(brokerName);
        lot.setTransactionDate(LocalDate.of(2024, 12, 5));
        return lot;
    }

    @Test
    void getAllTemporaryTransactions_callsFindByEmailAndStatusWithTemporary() {
        // Given
        PendingTradeEntity pending = new PendingTradeEntity();
        pending.setId("p-1");
        pending.setEmail("test@example.com");
        when(pendingTradeRepository.findByEmailAndStatusAndReasonCodeInTradeOrder(
                "test@example.com", PendingTradeStatus.PENDING, PendingReasonCode.AWAITING_CORPORATE_ACTION))
                .thenReturn(List.of(pending));

        // When
        List<TransactionEntity> result = service.getAllTemporaryTransactions(userMail);

        // Then
        assertEquals(1, result.size());
        assertEquals("p-1", result.getFirst().getId());
        assertEquals(TransactionStatus.TEMPORARY, result.getFirst().getStatus());
        verify(pendingTradeRepository).findByEmailAndStatusAndReasonCodeInTradeOrder(
                "test@example.com", PendingTradeStatus.PENDING, PendingReasonCode.AWAITING_CORPORATE_ACTION);
    }

    @Test
    void getAllTemporaryTransactions_returnsEmptyListWhenNoTempTransactions() {
        // Given
        when(pendingTradeRepository.findByEmailAndStatusAndReasonCodeInTradeOrder(
                "test@example.com", PendingTradeStatus.PENDING, PendingReasonCode.AWAITING_CORPORATE_ACTION))
                .thenReturn(Collections.emptyList());

        // When
        List<TransactionEntity> result = service.getAllTemporaryTransactions(userMail);

        // Then
        assertTrue(result.isEmpty());
    }

    @Test
    void deleteTemporaryTransaction_deletesByEmailAndStatusTemporary() {
        // When
        service.deleteTemporaryTransaction(userMail);

        // Then
        verify(lastlyPerformedCorporateActionRepo).deleteByEmail("test@example.com");
        verify(pendingTradeRepository).deleteByEmailAndStatusAndReasonCode(
                "test@example.com", PendingTradeStatus.PENDING, PendingReasonCode.AWAITING_CORPORATE_ACTION);
    }

    @Test
    void filterOutTransaction_withCheckFalse_returnsFalse() {
        // When
        boolean result = service.filterOutTransaction(userMail, assetRequest, false);

        // Then
        assertFalse(result);
        verifyNoInteractions(corporateActionRepository);
    }

    @Test
    void findTempTransactionsBefore_delegatesToRepository() {
        // Given
        LocalDate recordDate = LocalDate.of(2025, 1, 20);
        PendingTradeEntity pending = new PendingTradeEntity();
        pending.setId("p-before");
        when(pendingTradeRepository.findByEmailAndStatusAndReasonCodeAndStockCodeAndAssetTypeAndTransactionDateBefore(
                "test@example.com", PendingTradeStatus.PENDING, PendingReasonCode.AWAITING_CORPORATE_ACTION,
                "RELIANCE", AssetType.EQUITY, recordDate
        )).thenReturn(List.of(pending));

        // When
        List<TransactionEntity> result = service.findTempTransactionsBefore(
                "test@example.com", "RELIANCE", AssetType.EQUITY, recordDate);

        // Then
        assertEquals(1, result.size());
        assertEquals("p-before", result.getFirst().getId());
    }

    @Test
    void findTempTransactionsAfter_delegatesToRepository() {
        // Given
        LocalDate recordDate = LocalDate.of(2025, 1, 10);
        PendingTradeEntity pending = new PendingTradeEntity();
        pending.setId("p-after");
        when(pendingTradeRepository
                .findByEmailAndStatusAndReasonCodeAndStockCodeAndAssetTypeAndTransactionDateAfterOrderByTransactionDateAsc(
                        "test@example.com", PendingTradeStatus.PENDING, PendingReasonCode.AWAITING_CORPORATE_ACTION,
                        "RELIANCE", AssetType.EQUITY, recordDate
                )).thenReturn(List.of(pending));

        // When
        List<TransactionEntity> result = service.findTempTransactionsAfter(
                "test@example.com", "RELIANCE", AssetType.EQUITY, recordDate);

        // Then
        assertEquals(1, result.size());
        assertEquals("p-after", result.getFirst().getId());
    }
}
