package com.thiru.wealthlens.portfolio.trade.service.intake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SameDaySetOffTest {

    private static final UserMail USER = UserMail.from("same-day-unit@example.com");
    private static final LocalDate DAY = LocalDate.of(2025, 5, 2);

    @Mock
    private CorporateActionRepository corporateActionRepository;
    @Mock
    private HeldTradeService heldTradeService;

    private SameDaySetOff sameDaySetOff;

    @BeforeEach
    void setUp() {
        sameDaySetOff = new SameDaySetOff(new ImportFileReads(corporateActionRepository), heldTradeService);
        lenient().when(heldTradeService.resembledByHand(any(), any())).thenReturn(Optional.empty());
    }

    @Test
    void of_whenSeveralBuysMeetOneSale_matchesTheEarliestAndKeysOnlyTheSplitPartAnew() {
        // Given / When — buys of 4 and 6, then a sale of 7: 4 and 3 are squared off, 3 are delivered
        SameDaySetOff.Outcome outcome = setOff(row("a", TransactionType.BUY, 4, 100), row("b", TransactionType.BUY, 6, 101),
                row("c", TransactionType.SELL, 7, 110));

        // Then
        assertThat(described(outcome)).containsExactly("a BUY 4.0 INTRADAY", "b:intraday BUY 3.0 INTRADAY", "c SELL 7.0 INTRADAY",
                "b BUY 3.0 DELIVERY");
        assertThat(outcome.notes()).satisfiesExactly(
                day -> assertThat(day).isEqualTo("7 ACME bought and sold on 2025-05-02 recorded as intraday"),
                check -> assertThat(check).contains("trade-for-trade"));
    }

    @Test
    void of_whenTheSharesAreBoughtOnNseAndSoldOnBse_leavesBothAsDelivery() {
        // Given
        AssetRequest sale = row("b", TransactionType.SELL, 4, 110);
        sale.setExchangeName("BSE");

        // When
        SameDaySetOff.Outcome outcome = setOff(row("a", TransactionType.BUY, 10, 100), sale);

        // Then
        assertThat(described(outcome)).containsExactly("a BUY 10.0 DELIVERY", "b SELL 4.0 DELIVERY");
        assertThat(outcome.notes()).isEmpty();
    }

    @Test
    void of_whenTheAssetIsAFund_leavesBothAsDelivery() {
        // Given
        AssetRequest buy = row("a", TransactionType.BUY, 10, 100);
        AssetRequest sale = row("b", TransactionType.SELL, 4, 110);
        buy.setAssetType(AssetType.MUTUAL_FUND);
        sale.setAssetType(AssetType.MUTUAL_FUND);

        // When / Then
        assertThat(described(setOff(buy, sale))).containsExactly("a BUY 10.0 DELIVERY", "b SELL 4.0 DELIVERY");
    }

    @Test
    void of_whenTheDayIsInsideABuybacksWindow_leavesTheRowsForTheOwnersAnswer() {
        // Given
        CorporateActionEntity buyback = new CorporateActionEntity();
        buyback.setWindowOpens(DAY.minusDays(1));
        buyback.setWindowSettles(DAY.plusDays(1));
        when(corporateActionRepository.findByStockCodeAndTypeIn("ACME", CorporateActionType.TENDER_ACTIONS)).thenReturn(List.of(buyback));

        // When / Then
        assertThat(described(setOff(row("a", TransactionType.SELL, 10, 120), row("b", TransactionType.BUY, 6, 110))))
                .containsExactly("a SELL 10.0 DELIVERY", "b BUY 6.0 DELIVERY");
    }

    @Test
    void of_whenABuyAndASaleAreEqualInQuantityAndPrice_leavesThemToTheReturnedTenderCheck() {
        // Given / When / Then
        assertThat(described(setOff(row("a", TransactionType.SELL, 10, 120), row("b", TransactionType.BUY, 10, 120))))
                .containsExactly("a SELL 10.0 DELIVERY", "b BUY 10.0 DELIVERY");
    }

    @Test
    void of_whenTheFileSettlesTheRowsTradeForTrade_leavesThemAsDelivery() {
        // Given — the rows of the first test's kind, which set off when netted
        List<AssetRequest> rows = List.of(row("a", TransactionType.BUY, 10, 100), row("b", TransactionType.SELL, 4, 110));

        // When
        SameDaySetOff.Outcome outcome = sameDaySetOff.of(USER, rows, List.of(0, 1), Set.of(), Set.of(0, 1));

        // Then
        assertThat(described(outcome)).containsExactly("a BUY 10.0 DELIVERY", "b SELL 4.0 DELIVERY");
        assertThat(outcome.notes()).isEmpty();
    }

    private SameDaySetOff.Outcome setOff(AssetRequest... rows) {
        return sameDaySetOff.of(USER, List.of(rows), IntStream.range(0, rows.length).boxed().toList(), Set.of(), Set.of());
    }

    private static List<String> described(SameDaySetOff.Outcome outcome) {
        return outcome.parts().stream().map(SameDaySetOff.Part::request).map(request -> request.getIdempotencyKey() + " "
                + request.getTransactionType() + " " + request.getQuantity() + " " + request.getTradeNature()).toList();
    }

    private static AssetRequest row(String key, TransactionType side, double quantity, double price) {
        AssetRequest request = new AssetRequest();
        request.setIdempotencyKey(key);
        request.setStockCode("ACME");
        request.setBrokerName(BrokerName.ZERODHA);
        request.setAccountHolderId("holder-1");
        request.setExchangeName("NSE");
        request.setAssetType(AssetType.EQUITY);
        request.setTransactionType(side);
        request.setQuantity(quantity);
        request.setPrice(price);
        request.setTransactionDate(DAY);
        request.setTradeNature(TradeNature.DELIVERY);
        return request;
    }
}
