package com.thiru.wealthlens.portfolio.trade.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.repository.LastlyPerformedCorporateActionRepo;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TemporaryTransactionServiceTest {

    @Mock
    private CorporateActionRepository corporateActionRepository;

    @Mock
    private PendingTradeRepository pendingTradeRepository;

    @Mock
    private AppliedCorporateActionRepository appliedCorporateActionRepository;

    @Mock
    private LastlyPerformedCorporateActionRepo lastlyPerformedCorporateActionRepo;

    private TemporaryTransactionService service;

    private UserMail userMail;

    @BeforeEach
    void setUp() {
        service = new TemporaryTransactionService(
                new ImportFileReads(corporateActionRepository),
                pendingTradeRepository,
                appliedCorporateActionRepository,
                lastlyPerformedCorporateActionRepo
        );
        userMail = UserMail.from("test@example.com");
    }

    @Test
    void dueActions_whenAnUnappliedActionHasItsExDateOnOrBeforeTheTrade_isDue() {
        // Given -- a split with ex-date 20 Dec 2024, unperformed for this broker (W-540e3 E1)
        when(corporateActionRepository.findByStockCodeAndTypeIn(eq("RELIANCE"), any())).thenReturn(List.of(earlierSplit()));
        when(appliedCorporateActionRepository.existsByCorporateActionIdAndEmailAndBrokerName(any(), eq("test@example.com"),
                eq(BrokerName.ZERODHA))).thenReturn(false);

        // When / Then -- a 15 Jan 2025 trade applies it first
        assertFalse(service.dueActions(userMail, "RELIANCE", LocalDate.of(2025, 1, 15), BrokerName.ZERODHA).isEmpty());
    }

    @Test
    void dueActions_whenTheActionWasAlreadyApplied_isNotDue() {
        // Given -- the same split, already applied for this broker
        when(corporateActionRepository.findByStockCodeAndTypeIn(eq("RELIANCE"), any())).thenReturn(List.of(earlierSplit()));
        when(appliedCorporateActionRepository.existsByCorporateActionIdAndEmailAndBrokerName(any(), eq("test@example.com"),
                eq(BrokerName.ZERODHA))).thenReturn(true);

        // When / Then
        assertTrue(service.dueActions(userMail, "RELIANCE", LocalDate.of(2025, 1, 15), BrokerName.ZERODHA).isEmpty());
    }

    @Test
    void dueActions_whenTheExDateIsAfterTheTrade_isNotDue() {
        // Given -- a split whose ex-date is after the trade date (W-540e3 E1)
        CorporateActionEntity split = earlierSplit();
        split.setExDate(LocalDate.of(2025, 2, 1));
        when(corporateActionRepository.findByStockCodeAndTypeIn(eq("RELIANCE"), any())).thenReturn(List.of(split));

        // When / Then
        assertTrue(service.dueActions(userMail, "RELIANCE", LocalDate.of(2025, 1, 15), BrokerName.ZERODHA).isEmpty());
    }

    @Test
    void dueActions_whenAnActionHasNoExDateAndItsRecordDateIsAfterTheTrade_isNotDue() {
        // Given -- an action with no ex-date, its record date 20 Jun 2025; the trade is 2 May 2025 (W-556)
        CorporateActionEntity split = earlierSplit();
        split.setExDate(null);
        split.setRecordDate(LocalDate.of(2025, 6, 20));
        when(corporateActionRepository.findByStockCodeAndTypeIn(eq("RELIANCE"), any())).thenReturn(List.of(split));

        // When / Then
        assertTrue(service.dueActions(userMail, "RELIANCE", LocalDate.of(2025, 5, 2), BrokerName.ZERODHA).isEmpty());
    }

    @Test
    void dueActions_whenAnActionHasNoExDateAndItsRecordDateIsOnOrBeforeTheTrade_isDue() {
        // Given -- the same action; the trade is on its record date
        CorporateActionEntity split = earlierSplit();
        split.setExDate(null);
        split.setRecordDate(LocalDate.of(2025, 6, 20));
        when(corporateActionRepository.findByStockCodeAndTypeIn(eq("RELIANCE"), any())).thenReturn(List.of(split));
        when(appliedCorporateActionRepository.existsByCorporateActionIdAndEmailAndBrokerName(any(), eq("test@example.com"),
                eq(BrokerName.ZERODHA))).thenReturn(false);

        // When / Then
        assertEquals(1, service.dueActions(userMail, "RELIANCE", LocalDate.of(2025, 6, 20), BrokerName.ZERODHA).size());
    }

    private static CorporateActionEntity earlierSplit() {
        CorporateActionEntity split = new CorporateActionEntity();
        split.setStockCode("RELIANCE");
        split.setType(CorporateActionType.STOCK_SPLIT);
        split.setAssetType(AssetType.EQUITY);
        split.setRecordDate(LocalDate.of(2024, 12, 20));
        split.setExDate(LocalDate.of(2024, 12, 20));
        return split;
    }

    @Test
    void deleteTemporaryTransaction_deletesByEmailAndStatusTemporary() {
        // When
        service.deleteTemporaryTransaction(userMail);

        // Then
        verify(appliedCorporateActionRepository).deleteByEmail("test@example.com");
        verify(lastlyPerformedCorporateActionRepo).deleteByEmail("test@example.com");
        verify(pendingTradeRepository).deleteByEmailAndStatusAndReasonCode(
                "test@example.com", PendingTradeStatus.PENDING, PendingReasonCode.AWAITING_CORPORATE_ACTION);
    }

}
