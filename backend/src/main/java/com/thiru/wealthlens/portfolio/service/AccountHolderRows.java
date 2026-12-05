package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.AccountHolderMoved;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.entity.BrokerImportStartEntity;
import com.thiru.wealthlens.portfolio.repository.BrokerImportStartRepository;
import com.thiru.wealthlens.portfolio.repository.HeldTradeRepository;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** The portfolio's rows that name an account holder, moved with it when it is renamed or merged (W-502a, D-1273). */
@Component
@RequiredArgsConstructor
public class AccountHolderRows {

    private final PortfolioRepository portfolioRepository;
    private final TransactionRepository transactionRepository;
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final HeldTradeRepository heldTradeRepository;
    private final BrokerImportStartRepository brokerImportStartRepository;

    @EventListener
    public void move(AccountHolderMoved moved) {
        if (moved.isMerge()) {
            requireOneImportStartPerBroker(moved);
        }
        portfolioRepository.moveHolder(moved.email(), moved.fromId(), moved.toId(), moved.name());
        transactionRepository.moveHolder(moved.email(), moved.fromId(), moved.toId(), moved.name());
        tradeOutcomeRepository.moveHolder(moved.email(), moved.fromId(), moved.toId(), moved.name());
        heldTradeRepository.moveHolder(moved.email(), moved.fromId(), moved.toId(), moved.name());
        brokerImportStartRepository.moveHolder(moved.email(), moved.fromId(), moved.toId(), moved.name());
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
