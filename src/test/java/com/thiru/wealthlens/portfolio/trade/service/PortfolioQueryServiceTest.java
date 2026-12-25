package com.thiru.wealthlens.portfolio.trade.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.dto.AssetResponse;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.profitloss.service.ChargeViewAssembler;
import com.thiru.wealthlens.portfolio.profitloss.service.ProfitAndLossService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.DatePeriod;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PortfolioQueryServiceTest {

    private final UserMail userMail = UserMail.from("query@example.com");

    @Mock
    private PortfolioRepository portfolioRepository;

    @Mock
    private ProfitAndLossService profitAndLossService;

    @Mock
    private ChargeViewAssembler chargeViewAssembler;

    /** 00:30 on 1 February 2026 in Kolkata, still 31 January in UTC: "today" is the business zone's date (D-958). */
    @Spy
    private Clock clock = Clock.fixed(Instant.parse("2026-01-31T19:00:00Z"), ZoneId.of("Asia/Kolkata"));

    @Mock
    private HeldTradeService heldTradeService;

    @Mock
    private HoldingLedger holdingLedger;

    @Mock
    private InstrumentService instrumentService;

    @Mock
    private AccountHolders accountHolders;

    @InjectMocks
    private PortfolioQueryService portfolioQueryService;

    @Test
    void getAllStocks_whenAHoldingWasBoughtOnTwoDates_reportsTheDaysHeldForEach() {
        // Given -- 5 bought 400 days ago and 3 bought 30 days ago, one stock at one broker
        LocalDate today = LocalDate.of(2026, 2, 1);
        when(portfolioRepository.findByEmail(userMail.getEmail()))
                .thenReturn(List.of(lot(today.minusDays(400), 5.0), lot(today.minusDays(30), 3.0)));

        // When
        List<AssetResponse> holdings = portfolioQueryService.getAllStocks(userMail);

        // Then
        assertEquals(1, holdings.size());
        assertEquals(Map.of(today.minusDays(400).toString(), 400L, today.minusDays(30).toString(), 30L),
                holdings.getFirst().getDaysHeld());
        assertEquals(List.copyOf(holdings.getFirst().getTransactionQuantities().keySet()),
                List.copyOf(holdings.getFirst().getDaysHeld().keySet()));
    }

    @Test
    void getAllStocks_whenAnAllottedGoldBondRecordedNoMaturity_showsTheRegisteredOne() {
        // Given
        AssetEntity bond = lot(LocalDate.of(2024, 2, 28), 16.0);
        bond.setAssetType(AssetType.GOLD_BOND);
        when(portfolioRepository.findByEmail(userMail.getEmail())).thenReturn(List.of(bond));
        when(instrumentService.maturityOnFile("STOCK1")).thenReturn(Optional.of(LocalDate.of(2032, 2, 28)));

        // When
        List<AssetResponse> holdings = portfolioQueryService.getAllStocks(userMail);

        // Then
        assertEquals(LocalDate.of(2032, 2, 28), holdings.getFirst().getMaturityDate());
    }

    @Test
    void getAllStocks_whenAHoldingWasTraded_answersItsFirstAndLastTradedDays() {
        // Given
        AssetEntity traded = lot(LocalDate.of(2025, 3, 3), 5.0);
        AssetEntity allotted = lot(LocalDate.of(2025, 3, 3), 2.0);
        allotted.setStockCode("ALLOTTED");
        when(portfolioRepository.findByEmail(userMail.getEmail())).thenReturn(List.of(traded, allotted));
        when(holdingLedger.tradedDaysOf(userMail.getEmail(), Set.of("STOCK1", "ALLOTTED"))).thenReturn(Map.of(HoldingKey.of(traded),
                new DatePeriod(LocalDate.of(2025, 3, 3), LocalDate.of(2025, 9, 9))));

        // When
        Map<String, AssetResponse> holdings = portfolioQueryService.getAllStocks(userMail).stream()
                .collect(Collectors.toMap(AssetResponse::getStockCode, Function.identity()));

        // Then
        assertEquals(LocalDate.of(2025, 3, 3), holdings.get("STOCK1").getFirstTradedOn());
        assertEquals(LocalDate.of(2025, 9, 9), holdings.get("STOCK1").getLastTradedOn());
        assertNull(holdings.get("ALLOTTED").getFirstTradedOn());
    }

    private static AssetEntity lot(LocalDate boughtOn, double quantity) {
        AssetEntity lot = new AssetEntity();
        lot.setStockCode("STOCK1");
        lot.setBrokerName(BrokerName.ZERODHA);
        lot.setPrice(100.0);
        lot.setQuantity(quantity);
        lot.setTransactionDate(boughtOn);
        return lot;
    }
}
