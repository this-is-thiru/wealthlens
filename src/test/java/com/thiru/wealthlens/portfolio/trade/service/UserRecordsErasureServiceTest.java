package com.thiru.wealthlens.portfolio.trade.service;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.thiru.wealthlens.portfolio.charges.service.ChargeAccountService;
import com.thiru.wealthlens.portfolio.charges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.repository.CoveredPeriodRepository;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.holding.service.CustodyTransferService;
import com.thiru.wealthlens.portfolio.holding.service.HoldingCorrectionService;
import com.thiru.wealthlens.portfolio.holding.service.SecurityMovementService;
import com.thiru.wealthlens.portfolio.importing.service.BrokerImportStartService;
import com.thiru.wealthlens.portfolio.profitloss.service.ProfitAndLossService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

/**
 * Erasing everything one user owns.
 *
 * <p>Every table is cleared, and a failing delete is passed on rather than reported as a partial wipe: the wipe is one
 * transaction, so a failure leaves nothing erased (W-385f).
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
class UserRecordsErasureServiceTest {

    private static final String EMAIL = "test@example.com";
    private static final UserMail USER = UserMail.from(EMAIL);

    @Mock private PortfolioRepository portfolioRepository;
    @Mock private TradeOutcomeService tradeOutcomeService;
    @Mock private TransactionService transactionService;
    @Mock private ProfitAndLossService profitAndLossService;
    @Mock private AppliedCorporateActionRepository appliedCorporateActionRepository;
    @Mock private HoldingCorrectionService holdingCorrectionService;
    @Mock private UserChargeService userChargeService;
    @Mock private ChargeAccountService chargeAccountService;
    @Mock private BrokerImportStartService brokerImportStartService;
    @Mock private CoveredPeriodRepository coveredPeriodRepository;
    @Mock private HeldTradeService heldTradeService;
    @Mock private TradeAmendmentService tradeAmendmentService;
    @Mock private SecurityMovementService securityMovementService;
    @Mock private CustodyTransferService custodyTransferService;
    @Mock private AccountHolders accountHolders;

    @InjectMocks private UserRecordsErasureService service;

    /** Every collection this service is responsible for, and nothing left behind. */
    @Test
    @DisplayName("erase: clears every collection the user owns")
    void erase_whenCalled_clearsEveryCollection() {
        // When
        service.erase(USER);

        // Then
        verify(portfolioRepository).deleteByEmail(EMAIL);
        verify(tradeOutcomeService).deleteByEmail(USER);
        verify(transactionService).deleteTransactions(USER);
        verify(profitAndLossService).deleteProfitAndLoss(USER);
        verify(appliedCorporateActionRepository).deleteByEmail(EMAIL);
        verify(holdingCorrectionService).deleteByEmail(EMAIL);
        verify(userChargeService).deleteByEmail(EMAIL);
        verify(chargeAccountService).deleteByEmail(EMAIL);
        verify(brokerImportStartService).deleteByEmail(EMAIL);
        verify(heldTradeService).deleteByEmail(EMAIL);
        verify(tradeAmendmentService).deleteByEmail(EMAIL);
        verify(securityMovementService).deleteByEmail(EMAIL);
        verify(custodyTransferService).deleteByEmail(EMAIL);
        verify(accountHolders).deleteByEmail(EMAIL);
    }

    @Test
    void erase_whenCalled_deletesTheUsersCoveredPeriods() {
        // When
        service.erase(USER);

        // Then
        verify(coveredPeriodRepository).deleteByEmail(EMAIL);
    }

    /** A failing delete is passed on, so the one transaction rolls every delete back (W-385f). */
    @Test
    @DisplayName("erase: a failing delete is passed on, not reported as a partial wipe")
    void erase_whenADeleteFails_passesTheFailureOn() {
        // Given
        DataAccessResourceFailureException down = new DataAccessResourceFailureException("database down");
        doThrow(down).when(userChargeService).deleteByEmail(EMAIL);

        // When
        DataAccessResourceFailureException thrown = assertThrows(DataAccessResourceFailureException.class, () -> service.erase(USER));

        // Then
        assertSame(down, thrown);
        verify(chargeAccountService, never()).deleteByEmail(EMAIL);
    }
}
