package com.thiru.wealthlens.portfolio.holding.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.dto.OpenLot;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OpenLotsServiceTest {

    private static final String EMAIL = "holder@example.com";
    private static final TradeHolder ASHA = new TradeHolder("asha");

    @Mock
    private PortfolioRepository portfolioRepository;
    @Mock
    private AccountHolders accountHolders;
    @InjectMocks
    private OpenLotsService service;

    private static AssetEntity lot(String stock, String holderId, Double quantity) {
        AssetEntity lot = new AssetEntity();
        lot.setStockCode(stock);
        lot.setAssetType(AssetType.EQUITY);
        lot.setExchangeName("NSE");
        lot.setBrokerName(BrokerName.ZERODHA);
        lot.setAccountHolderId(holderId);
        lot.setQuantity(quantity);
        lot.setTransactionDate(LocalDate.of(2025, 6, 1));
        return lot;
    }

    @Test
    void openLots_whenALotIsHeld_givesItsFactsAndItsHoldersName() {
        // Given
        when(portfolioRepository.findByEmail(EMAIL)).thenReturn(List.of(lot("HELD", "asha", 10.0)));
        when(accountHolders.names(List.of("asha"))).thenReturn(Map.of("asha", "Asha"));

        // When
        List<OpenLot> lots = service.openLots(EMAIL, ASHA);

        // Then
        assertThat(lots).containsExactly(new OpenLot("HELD", AssetType.EQUITY, 10, LocalDate.of(2025, 6, 1), Optional.of("NSE"),
                Optional.of(BrokerName.ZERODHA), Optional.of("Asha")));
    }

    /** W-485, W-502a: another holder's lot is not this holder's, whatever name it carries. */
    @Test
    void openLots_whenLotsAreSoldOutOrAnotherHolders_leavesThemOut() {
        // Given
        when(portfolioRepository.findByEmail(EMAIL)).thenReturn(List.of(lot("SOLD", "asha", 0.0), lot("NONE", "asha", null),
                lot("RAVI", "ravi", 4.0), lot("HELD", "asha", 10.0), lot("NEXT", "asha", 1.0)));
        when(accountHolders.names(List.of("asha", "asha"))).thenReturn(Map.of("asha", "Asha"));

        // When
        List<OpenLot> lots = service.openLots(EMAIL, ASHA);

        // Then — in the order the store gave them
        assertThat(lots).extracting(OpenLot::stockCode).containsExactly("HELD", "NEXT");
    }

    @Test
    void openLots_whenALotRecordsNoExchangeOrBrokerAndItsHolderIsGone_saysSo() {
        // Given
        AssetEntity bare = lot("HELD", "asha", 10.0);
        bare.setExchangeName(null);
        bare.setBrokerName(null);
        when(portfolioRepository.findByEmail(EMAIL)).thenReturn(List.of(bare));
        when(accountHolders.names(List.of("asha"))).thenReturn(Map.of());

        // When
        OpenLot lot = service.openLots(EMAIL, ASHA).getFirst();

        // Then
        assertThat(lot.exchangeName()).isEmpty();
        assertThat(lot.brokerName()).isEmpty();
        assertThat(lot.holderName()).isEmpty();
    }
}
