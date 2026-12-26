package com.thiru.wealthlens.portfolio.holding.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.repository.UserChargeRepository;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.repository.LastlyPerformedCorporateActionRepo;
import com.thiru.wealthlens.portfolio.holding.dto.BrokerHolderResetResponse;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingsReset;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.holding.repository.CoveredPeriodRepository;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.holding.repository.HoldingCorrectionRepository;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.importing.repository.BrokerImportStartRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.profitloss.service.ChargeYearRefold;
import com.thiru.wealthlens.portfolio.profitloss.service.HolderYearRefold;
import com.thiru.wealthlens.portfolio.profitloss.service.ProfitAndLossService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.HeldTradeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TradeAmendmentRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
class BrokerHolderResetServiceTest {

    private static final String USER = "u@example.com";
    private static final String HOLDER_ID = "holder-1";

    @Mock private AccountHolders accountHolders;
    @Mock private CustodyTransferRepository custodyTransferRepository;
    @Mock private PortfolioRepository portfolioRepository;
    @Mock private TradeOutcomeRepository tradeOutcomeRepository;
    @Mock private TransactionRepository transactionRepository;
    @Mock private TradeAmendmentRepository tradeAmendmentRepository;
    @Mock private HoldingCorrectionRepository holdingCorrectionRepository;
    @Mock private SecurityMovementRepository securityMovementRepository;
    @Mock private HeldTradeRepository heldTradeRepository;
    @Mock private PendingTradeRepository pendingTradeRepository;
    @Mock private CoveredPeriodRepository coveredPeriodRepository;
    @Mock private BrokerImportStartRepository brokerImportStartRepository;
    @Mock private UserChargeRepository userChargeRepository;
    @Mock private AppliedCorporateActionRepository appliedCorporateActionRepository;
    @Mock private LastlyPerformedCorporateActionRepo lastlyPerformedCorporateActionRepo;
    @Mock private ProfitAndLossService profitAndLossService;
    @Mock private ApplicationEventPublisher events;
    @Mock private EntityManager entityManager;

    private BrokerHolderResetService service;

    @BeforeEach
    void setUp() {
        service = new BrokerHolderResetService(accountHolders, custodyTransferRepository, portfolioRepository,
                tradeOutcomeRepository, transactionRepository, tradeAmendmentRepository, holdingCorrectionRepository,
                securityMovementRepository, heldTradeRepository, pendingTradeRepository, coveredPeriodRepository,
                brokerImportStartRepository, userChargeRepository, appliedCorporateActionRepository,
                lastlyPerformedCorporateActionRepo, new HolderYearRefold(tradeOutcomeRepository,
                new ChargeYearRefold(userChargeRepository, profitAndLossService), profitAndLossService), events, entityManager);
    }

    @Test
    void reset_whenConfirmHolderNameDoesNotMatchExactly_refusesWith400AndDeletesNothing() {
        // Given
        when(accountHolders.resolve(USER, Optional.of(HOLDER_ID))).thenReturn(holder("Self"));

        // When / Then — case or whitespace mismatch is refused
        assertThatThrownBy(() -> service.reset(USER, HOLDER_ID, BrokerName.ZERODHA, "self"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.reset(USER, HOLDER_ID, BrokerName.ZERODHA, " Self "))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(custodyTransferRepository, portfolioRepository, tradeOutcomeRepository,
                transactionRepository, profitAndLossService, events);
    }

    @Test
    void reset_whenLiveCustodyTransferTouchesBroker_refusesNamingTransferIdAndDateAndDeletesNothing() {
        // Given
        when(accountHolders.resolve(USER, Optional.of(HOLDER_ID))).thenReturn(holder("Self"));
        CustodyTransferEntity transfer = new CustodyTransferEntity();
        transfer.setId("txf-42");
        transfer.setTransferDate(LocalDate.of(2023, 7, 15));
        transfer.setFromBroker(BrokerName.ZERODHA);
        transfer.setToBroker(BrokerName.UPSTOX);
        when(custodyTransferRepository.findLiveTouchingBroker(USER, HOLDER_ID, BrokerName.ZERODHA))
                .thenReturn(List.of(transfer));

        // When / Then
        assertThatThrownBy(() -> service.reset(USER, HOLDER_ID, BrokerName.ZERODHA, "Self"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("txf-42")
                .hasMessageContaining("2023-07-15");
        verifyNoInteractions(portfolioRepository, tradeOutcomeRepository, transactionRepository,
                profitAndLossService, events);
    }

    @Test
    void reset_whenAnotherHolderStillHoldsStockAtBroker_keepsWatermarkForThatStockAndDeletesUnusedOne() {
        // Given
        when(accountHolders.resolve(USER, Optional.of(HOLDER_ID))).thenReturn(holder("Self"));
        when(custodyTransferRepository.findLiveTouchingBroker(USER, HOLDER_ID, BrokerName.ZERODHA)).thenReturn(List.of());
        TradeOutcomeEntity outcome = new TradeOutcomeEntity();
        outcome.setAssetType(AssetType.EQUITY);
        outcome.setSellDate(LocalDate.of(2023, 6, 1));
        when(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndBrokerName(USER, HOLDER_ID, BrokerName.ZERODHA))
                .thenReturn(List.of(outcome));
        TransactionEntity trade = new TransactionEntity();
        trade.setId("t-1");
        trade.setStockCode("INFY");
        when(transactionRepository.findByEmailAndAccountHolderIdAndBrokerName(USER, HOLDER_ID, BrokerName.ZERODHA))
                .thenReturn(List.of(trade));
        when(userChargeRepository.findByEmailAndAccountHolderIdAndBrokerNameAndEventIn(
                USER, HOLDER_ID, BrokerName.ZERODHA, BrokerHolderResetService.TRADE_CHARGE_EVENTS))
                .thenReturn(List.of());
        AssetEntity infyLot = new AssetEntity();
        infyLot.setStockCode("INFY");
        AssetEntity tcsLot = new AssetEntity();
        tcsLot.setStockCode("TCS");
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(USER, BrokerName.ZERODHA, HOLDER_ID))
                .thenReturn(List.of(infyLot, tcsLot));
        when(appliedCorporateActionRepository.findByEmailAndAccountHolderIdAndBrokerName(USER, HOLDER_ID, BrokerName.ZERODHA))
                .thenReturn(List.of());
        when(portfolioRepository.existsByEmailAndBrokerNameAndStockCode(USER, BrokerName.ZERODHA, "INFY")).thenReturn(false);
        when(portfolioRepository.existsByEmailAndBrokerNameAndStockCode(USER, BrokerName.ZERODHA, "TCS")).thenReturn(true);
        when(lastlyPerformedCorporateActionRepo.deleteByEmailAndBrokerNameAndStockCode(USER, BrokerName.ZERODHA, "INFY"))
                .thenReturn(1L);
        when(tradeOutcomeRepository.findByEmailAndSellDateBetween(eq(USER), any(), any())).thenReturn(List.of());
        when(userChargeRepository.findByEmailAndAccountHolderIdAndEventInAndTransactionDateBetween(
                eq(USER), eq(HOLDER_ID), eq(BrokerHolderResetService.TRADE_CHARGE_EVENTS), any(), any()))
                .thenReturn(List.of());

        // When
        BrokerHolderResetResponse response = service.reset(USER, HOLDER_ID, BrokerName.ZERODHA, "Self");

        // Then
        assertThat(response.corporateActionWatermarks()).isEqualTo(1L);
        assertThat(response.recomputedFinancialYears()).containsExactly("2023-2024");
        verify(lastlyPerformedCorporateActionRepo).deleteByEmailAndBrokerNameAndStockCode(USER, BrokerName.ZERODHA, "INFY");
        verify(lastlyPerformedCorporateActionRepo, never())
                .deleteByEmailAndBrokerNameAndStockCode(USER, BrokerName.ZERODHA, "TCS");
        verify(profitAndLossService).recomputeGains(USER, HOLDER_ID, "2023-2024", List.of());
        verify(profitAndLossService).recomputeCharges(USER, HOLDER_ID, "2023-2024", List.of());
        verify(events).publishEvent(new HoldingsReset(USER, HOLDER_ID, BrokerName.ZERODHA, List.of("2023-2024")));
    }

    @Test
    void reset_whenHeldTradesExistAtTwoBrokers_deletesOnlyTheResetBrokersHeldTrades() {
        // Given
        when(accountHolders.resolve(USER, Optional.of(HOLDER_ID))).thenReturn(holder("Self"));
        when(custodyTransferRepository.findLiveTouchingBroker(USER, HOLDER_ID, BrokerName.ZERODHA)).thenReturn(List.of());
        when(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndBrokerName(USER, HOLDER_ID, BrokerName.ZERODHA))
                .thenReturn(List.of());
        when(transactionRepository.findByEmailAndAccountHolderIdAndBrokerName(USER, HOLDER_ID, BrokerName.ZERODHA))
                .thenReturn(List.of());
        when(userChargeRepository.findByEmailAndAccountHolderIdAndBrokerNameAndEventIn(
                USER, HOLDER_ID, BrokerName.ZERODHA, BrokerHolderResetService.TRADE_CHARGE_EVENTS))
                .thenReturn(List.of());
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(USER, BrokerName.ZERODHA, HOLDER_ID))
                .thenReturn(List.of());
        when(appliedCorporateActionRepository.findByEmailAndAccountHolderIdAndBrokerName(USER, HOLDER_ID, BrokerName.ZERODHA))
                .thenReturn(List.of());
        when(heldTradeRepository.deleteByEmailAndAccountHolderIdAndBrokerName(USER, HOLDER_ID, BrokerName.ZERODHA))
                .thenReturn(1L);

        // When
        BrokerHolderResetResponse response = service.reset(USER, HOLDER_ID, BrokerName.ZERODHA, "Self");

        // Then
        assertThat(response.deletedHeldTrades()).isEqualTo(1L);
        verify(heldTradeRepository).deleteByEmailAndAccountHolderIdAndBrokerName(USER, HOLDER_ID, BrokerName.ZERODHA);
        verify(heldTradeRepository, never())
                .deleteByEmailAndAccountHolderIdAndBrokerName(USER, HOLDER_ID, BrokerName.UPSTOX);
    }

    @Test
    void reset_whenTheHolderHasAmcCharges_refoldsChargesFromTradeChargesOnly() {
        // Given
        when(accountHolders.resolve(USER, Optional.of(HOLDER_ID))).thenReturn(holder("Self"));
        when(custodyTransferRepository.findLiveTouchingBroker(USER, HOLDER_ID, BrokerName.ZERODHA)).thenReturn(List.of());
        TradeOutcomeEntity outcome = new TradeOutcomeEntity();
        outcome.setAssetType(AssetType.EQUITY);
        outcome.setSellDate(LocalDate.of(2023, 6, 1));
        when(tradeOutcomeRepository.findByEmailAndAccountHolderIdAndBrokerName(USER, HOLDER_ID, BrokerName.ZERODHA))
                .thenReturn(List.of(outcome));
        when(transactionRepository.findByEmailAndAccountHolderIdAndBrokerName(USER, HOLDER_ID, BrokerName.ZERODHA))
                .thenReturn(List.of());
        when(userChargeRepository.findByEmailAndAccountHolderIdAndBrokerNameAndEventIn(
                USER, HOLDER_ID, BrokerName.ZERODHA, BrokerHolderResetService.TRADE_CHARGE_EVENTS))
                .thenReturn(List.of());
        when(portfolioRepository.findByEmailAndBrokerNameAndAccountHolderId(USER, BrokerName.ZERODHA, HOLDER_ID))
                .thenReturn(List.of());
        when(appliedCorporateActionRepository.findByEmailAndAccountHolderIdAndBrokerName(USER, HOLDER_ID, BrokerName.ZERODHA))
                .thenReturn(List.of());
        when(tradeOutcomeRepository.findByEmailAndSellDateBetween(eq(USER), any(), any())).thenReturn(List.of());

        UserChargeEntity remainingBuyCharge = new UserChargeEntity();
        remainingBuyCharge.setBrokerName(BrokerName.UPSTOX);
        remainingBuyCharge.setEvent(ChargeEvent.BUY);
        remainingBuyCharge.setTransactionDate(LocalDate.of(2023, 4, 12));
        when(userChargeRepository.findByEmailAndAccountHolderIdAndEventInAndTransactionDateBetween(
                eq(USER), eq(HOLDER_ID), eq(BrokerHolderResetService.TRADE_CHARGE_EVENTS), any(), any()))
                .thenReturn(List.of(remainingBuyCharge));

        // When
        service.reset(USER, HOLDER_ID, BrokerName.ZERODHA, "Self");

        // Then
        verify(profitAndLossService).recomputeCharges(USER, HOLDER_ID, "2023-2024", List.of(remainingBuyCharge));
    }

    private static AccountHolderEntity holder(String name) {
        AccountHolderEntity entity = new AccountHolderEntity();
        entity.setId(HOLDER_ID);
        entity.setEmail(USER);
        entity.setName(name);
        return entity;
    }
}
