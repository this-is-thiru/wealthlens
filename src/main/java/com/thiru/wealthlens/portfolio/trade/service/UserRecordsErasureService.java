package com.thiru.wealthlens.portfolio.trade.service;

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
import com.thiru.wealthlens.portfolio.trade.dto.UserRecordCounts;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Erases everything one user owns.
 *
 * <p>Lifted out of {@code PortfolioService}, which is where it grew and not where it belonged: the
 * list of collections a wipe is responsible for is a fact about the <em>user's records</em>, not
 * about the portfolio, and burying it among the trade paths is how two collections came to be
 * missed when the charges engine added them. One class, one list, one place to add to.
 *
 * <h2>All or nothing</h2>
 * Every table this erases is on PostgreSQL (W-337e, D-949) and the wipe is one {@link Transactional} call, so a delete that
 * fails, at its statement or at the flush, rolls every delete back and passes the failure on: the route answers 500 and
 * nothing is erased (probed, W-385f, D-1118). A per-delete catch once reported a partial wipe; the failure reached it only
 * outside the catch, so it is gone.
 *
 * <h2>What is not erased here</h2>
 * Only the portfolio's records. At account erasure each module erases its own through a {@code PersonalDataHolder}:
 * this through {@code PortfolioRecordErasure}, the tax side through {@code TaxAccountErasure}, the privacy records through
 * {@code PrivacyRecordErasure} and the login through {@code LoginErasure} (CE-5, closed). Called on its own, as "clear my
 * records", it leaves the login and the tax side as they are.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class UserRecordsErasureService {

    private final PortfolioRepository portfolioRepository;
    private final AccountHolders accountHolders;
    private final TradeOutcomeService tradeOutcomeService;
    private final TransactionService transactionService;
    private final ProfitAndLossService profitAndLossService;
    private final AppliedCorporateActionRepository appliedCorporateActionRepository;
    private final HoldingCorrectionService holdingCorrectionService;
    private final UserChargeService userChargeService;
    private final ChargeAccountService chargeAccountService;
    private final BrokerImportStartService brokerImportStartService;
    private final CoveredPeriodRepository coveredPeriodRepository;
    private final HeldTradeService heldTradeService;
    private final TradeAmendmentService tradeAmendmentService;
    private final SecurityMovementService securityMovementService;
    private final CustodyTransferService custodyTransferService;
    private final UserRecordTotals userRecordTotals;

    /**
     * Clears every table this user owns, holdings first and charges last, the order they were written in. Nothing depends on
     * the order: each delete stands alone, and all of them commit together.
     */
    public void erase(UserMail userMail) {
        String email = userMail.getEmail();
        log.info("Initiated deletion of all records of user: {}", email);
        portfolioRepository.deleteByEmail(email);
        tradeOutcomeService.deleteByEmail(userMail);
        transactionService.deleteTransactions(userMail);
        profitAndLossService.deleteProfitAndLoss(userMail);
        // Left behind, these would mark the actions as performed when the same trades are uploaded again.
        appliedCorporateActionRepository.deleteByEmail(email);
        holdingCorrectionService.deleteByEmail(email);
        tradeAmendmentService.deleteByEmail(email);
        securityMovementService.deleteByEmail(email);
        custodyTransferService.deleteByEmail(email);
        userChargeService.deleteByEmail(email);
        chargeAccountService.deleteByEmail(email);
        brokerImportStartService.deleteByEmail(email);
        coveredPeriodRepository.deleteByEmail(email);
        heldTradeService.deleteByEmail(email);
        accountHolders.deleteByEmail(email);
        log.info("Deleted all records of user: {}", email);
    }

    /** {@link #erase}, answering how many rows of each table were deleted: those on file as the transaction began to delete (W-936). */
    public UserRecordCounts reset(UserMail userMail) {
        UserRecordCounts deleted = userRecordTotals.of(userMail.getEmail());
        erase(userMail);
        return deleted;
    }
}
