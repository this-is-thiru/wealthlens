package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.OutsourcedTradeMoveResponse;
import com.thiru.wealthlens.portfolio.dto.OutsourcedTradesMoved;
import com.thiru.wealthlens.portfolio.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.enums.AccountType;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moves every OUTSOURCED trade on the login's own holder to the holder it belongs to (W-505a, D-1276 C1a). V35 gave a trade naming
 * no holder the login's own, so another person's trades can sit there; profit and loss is kept per holder since W-505a, and the
 * by-holder rebuild run after this files them under their person. All or nothing; a second run finds none and moves nothing. A
 * one-time operation, removed by W-507 once runbook §1.31 is logged for every database.
 */
@Service
@Log4j2
@Transactional
@RequiredArgsConstructor
public class OutsourcedTradeMove {

    static final String TO_OWN = "The OUTSOURCED trades are already on the account's own holder; name the holder they belong to";

    private final AccountHolders accountHolders;
    private final PortfolioRepository portfolioRepository;
    private final TransactionRepository transactionRepository;
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final ApplicationEventPublisher events;

    public OutsourcedTradeMoveResponse moveFromOwn(String email, String toHolderId) {
        AccountHolderEntity to = accountHolders.resolve(email, Optional.of(toHolderId));
        if (to.isOwn()) {
            throw new BadRequestException(TO_OWN);
        }
        String ownId = accountHolders.own(email).getId();
        Set<String> transactionIds = Set.copyOf(transactionRepository.findIdsOfType(email, ownId, AccountType.OUTSOURCED));
        int lots = portfolioRepository.moveHolderOfType(email, ownId, to.getId(), AccountType.OUTSOURCED);
        int transactions = transactionRepository.moveHolderOfType(email, ownId, to.getId(), AccountType.OUTSOURCED);
        int tradeOutcomes = tradeOutcomeRepository.moveHolderOfType(email, ownId, to.getId(), AccountType.OUTSOURCED);
        events.publishEvent(new OutsourcedTradesMoved(email, ownId, to.getId(), transactionIds));
        log.info("Moved {} lots, {} transactions and {} trade outcomes of type OUTSOURCED from the own holder to {}", lots,
                transactions, tradeOutcomes, to.getId());
        return new OutsourcedTradeMoveResponse(lots, transactions, tradeOutcomes);
    }
}
