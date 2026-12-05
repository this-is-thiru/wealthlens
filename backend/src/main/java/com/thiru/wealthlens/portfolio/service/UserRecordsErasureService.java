package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.brokercharges.service.ChargeAccountService;
import com.thiru.wealthlens.brokercharges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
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
 * Insurance policies, salary profiles and tax computations carry this user's email too. They live
 * in modules {@code portfolio} may not depend on, so reaching them needs an application event
 * rather than a call, and each module would own its own erasure. Out of scope deliberately —
 * recorded as CE-5 ({@code docs/modules/brokercharges.md} §10) rather than left to be rediscovered.
 * The login credential in {@code auth} is also untouched: this clears a user's records, it does not
 * close their account.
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
    private final TemporaryTransactionService temporaryTransactionService;
    private final UserChargeService userChargeService;
    private final ChargeAccountService chargeAccountService;
    private final BrokerImportStartService brokerImportStartService;
    private final HeldTradeService heldTradeService;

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
        // Temporary transactions are `transactions` rows carrying status = TEMPORARY. This also clears
        // lastly_performed_corporate_action, which would otherwise suppress corporate actions when the same data is uploaded again.
        temporaryTransactionService.deleteTemporaryTransaction(userMail);
        userChargeService.deleteByEmail(email);
        chargeAccountService.deleteByEmail(email);
        brokerImportStartService.deleteByEmail(email);
        heldTradeService.deleteByEmail(email);
        accountHolders.deleteByEmail(email);
        log.info("Deleted all records of user: {}", email);
    }
}
