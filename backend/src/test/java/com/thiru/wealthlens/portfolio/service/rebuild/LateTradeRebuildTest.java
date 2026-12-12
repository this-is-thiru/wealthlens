package com.thiru.wealthlens.portfolio.service.rebuild;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.StockLastTrade;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** The filter that decides whether a recorded trade rebuilds its key (W-540d2c). */
@ExtendWith(MockitoExtension.class)
class LateTradeRebuildTest {

    private static final String EMAIL = "late@example.com";
    private static final String HOLDER = "holder";

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private HoldingRebuild holdingRebuild;

    @InjectMocks
    private LateTradeRebuild lateTradeRebuild;

    @Test
    void rebuildIfLate_whenTheTradeIsBeforeTheKeysLastTrade_rebuildsTheKey() {
        // Given — the key's last trade is 1 June; this trade is dated 1 March, before it
        when(transactionRepository.findLastTradeDates(EMAIL, BrokerName.ZERODHA, HOLDER))
                .thenReturn(List.of(new StockLastTrade("INFY", LocalDate.of(2024, 6, 1))));

        // When
        lateTradeRebuild.rebuildIfLate(UserMail.from(EMAIL), trade("2024-03-01"));

        // Then
        verify(holdingRebuild).rebuild(UserMail.from(EMAIL), new HoldingKey(EMAIL, "INFY", BrokerName.ZERODHA, HOLDER));
    }

    @Test
    void rebuildIfLate_whenTheTradeIsTheKeysLatest_doesNothing() {
        // Given — the trade's own date is the key's last, so it is in order
        when(transactionRepository.findLastTradeDates(EMAIL, BrokerName.ZERODHA, HOLDER))
                .thenReturn(List.of(new StockLastTrade("INFY", LocalDate.of(2024, 3, 1))));

        // When
        lateTradeRebuild.rebuildIfLate(UserMail.from(EMAIL), trade("2024-03-01"));

        // Then
        verify(holdingRebuild, never()).rebuild(any(), any());
    }

    @Test
    void rebuildIfLate_whenTheKeyHasNoTradeYet_doesNothing() {
        // Given — a first trade for the key
        when(transactionRepository.findLastTradeDates(EMAIL, BrokerName.ZERODHA, HOLDER)).thenReturn(List.of());

        // When
        lateTradeRebuild.rebuildIfLate(UserMail.from(EMAIL), trade("2024-03-01"));

        // Then
        verify(holdingRebuild, never()).rebuild(any(), any());
    }

    @Test
    void rebuildIfLate_whenOnlyAnotherStockIsLater_doesNotRebuildThisKey() {
        // Given — a later trade of a different stock of the same holder
        when(transactionRepository.findLastTradeDates(EMAIL, BrokerName.ZERODHA, HOLDER))
                .thenReturn(List.of(new StockLastTrade("TCS", LocalDate.of(2024, 6, 1))));

        // When
        lateTradeRebuild.rebuildIfLate(UserMail.from(EMAIL), trade("2024-03-01"));

        // Then
        verify(holdingRebuild, never()).rebuild(any(), any());
    }

    private static AssetRequest trade(String date) {
        AssetRequest request = new AssetRequest();
        request.setEmail(EMAIL);
        request.setStockCode("INFY");
        request.setBrokerName(BrokerName.ZERODHA);
        request.setAccountHolderId(HOLDER);
        request.setTransactionDate(LocalDate.parse(date));
        return request;
    }
}
