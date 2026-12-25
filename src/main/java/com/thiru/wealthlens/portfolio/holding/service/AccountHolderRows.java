package com.thiru.wealthlens.portfolio.holding.service;

import com.thiru.wealthlens.portfolio.event.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderMoved;
import com.thiru.wealthlens.portfolio.holding.repository.CoveredPeriodRepository;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.importing.entity.BrokerImportStartEntity;
import com.thiru.wealthlens.portfolio.importing.repository.BrokerImportStartRepository;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** The portfolio's rows that name an account holder, moved with it when it is merged (W-502a, D-1273). */
@Component
@RequiredArgsConstructor
public class AccountHolderRows {

    private final PortfolioRepository portfolioRepository;
    private final TransactionRepository transactionRepository;
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final PendingTradeRepository pendingTradeRepository;
    private final CoveredPeriodRepository coveredPeriodRepository;
    private final BrokerImportStartRepository brokerImportStartRepository;
    private final AppliedCorporateActionRepository appliedCorporateActionRepository;
    private final SecurityMovementRepository securityMovementRepository;
    private final CustodyTransferRepository custodyTransferRepository;

    @EventListener
    public void move(AccountHolderMoved moved) {
        requireOneImportStartPerBroker(moved);
        portfolioRepository.moveHolder(moved.email(), moved.fromId(), moved.toId());
        transactionRepository.moveHolder(moved.email(), moved.fromId(), moved.toId());
        tradeOutcomeRepository.moveHolder(moved.email(), moved.fromId(), moved.toId());
        pendingTradeRepository.moveHolder(moved.email(), moved.fromId(), moved.toId());
        coveredPeriodRepository.moveHolder(moved.email(), moved.fromId(), moved.toId());
        brokerImportStartRepository.moveHolder(moved.email(), moved.fromId(), moved.toId());
        securityMovementRepository.moveHolder(moved.email(), moved.fromId(), moved.toId());
        securityMovementRepository.moveCounterpartyHolder(moved.email(), moved.fromId(), moved.toId());
        custodyTransferRepository.moveHolder(moved.email(), moved.fromId(), moved.toId());
        moveAppliedCorporateActions(moved);
    }

    private void moveAppliedCorporateActions(AccountHolderMoved moved) {
        for (AppliedCorporateActionEntity row : appliedCorporateActionRepository.findByEmailAndAccountHolderId(
                moved.email(), moved.fromId())) {
            if (appliedCorporateActionRepository.existsByCorporateActionIdAndEmailAndBrokerNameAndAccountHolderId(
                    row.getCorporateActionId(), moved.email(), row.getBrokerName(), moved.toId())) {
                appliedCorporateActionRepository.delete(row);
            } else {
                row.setAccountHolderId(moved.toId());
                appliedCorporateActionRepository.save(row);
            }
        }
    }

    /** A holder's imports from a broker start on one date: two holders that both set one for a broker cannot become one. */
    private void requireOneImportStartPerBroker(AccountHolderMoved moved) {
        Set<BrokerName> merged = brokers(moved.email(), moved.fromId());
        Set<BrokerName> shared = brokers(moved.email(), moved.toId()).stream().filter(merged::contains).collect(Collectors.toSet());
        if (!shared.isEmpty()) {
            throw new BadRequestException("Both holders have an import start for " + shared.stream().sorted().toList()
                    + "; the merge would leave two starts for one holder");
        }
    }

    private Set<BrokerName> brokers(String email, String holderId) {
        return brokerImportStartRepository.findByEmailAndAccountHolderId(email, holderId).stream()
                .map(BrokerImportStartEntity::getBrokerName).collect(Collectors.toSet());
    }
}
