package com.thiru.wealthlens.portfolio.holding.service;

import com.thiru.wealthlens.portfolio.event.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderMoved;
import com.thiru.wealthlens.portfolio.holding.repository.CoveredPeriodRepository;
import com.thiru.wealthlens.portfolio.holding.repository.CustodyTransferRepository;
import com.thiru.wealthlens.portfolio.holding.repository.HoldingCorrectionRepository;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.importing.entity.BrokerImportStartEntity;
import com.thiru.wealthlens.portfolio.importing.repository.BrokerImportStartRepository;
import com.thiru.wealthlens.portfolio.profitloss.entity.ProfitAndLossEntity;
import com.thiru.wealthlens.portfolio.profitloss.repository.ProfitAndLossRepository;
import com.thiru.wealthlens.portfolio.profitloss.service.HolderYearRefold;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.repository.HeldTradeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.util.ArrayList;
import java.util.List;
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
    private final HeldTradeRepository heldTradeRepository;
    private final HoldingCorrectionRepository holdingCorrectionRepository;
    private final ProfitAndLossRepository profitAndLossRepository;
    private final HolderYearRefold holderYearRefold;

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
        heldTradeRepository.moveHolder(moved.email(), moved.fromId(), moved.toId());
        holdingCorrectionRepository.moveHolder(moved.email(), moved.fromId(), moved.toId());
        moveAppliedCorporateActions(moved);
        joinProfitAndLossYears(moved);
    }

    /** A holder has one row a year: a year only the merged holder has moves as it is, one both have is folded again from both's rows. */
    private void joinProfitAndLossYears(AccountHolderMoved moved) {
        List<FinancialYear> inBoth = new ArrayList<>();
        for (ProfitAndLossEntity year : profitAndLossRepository.findByEmailAndAccountHolderId(moved.email(), moved.fromId())) {
            if (profitAndLossRepository.findByEmailAndAccountHolderIdAndFinancialYear(moved.email(), moved.toId(),
                    year.getFinancialYear()).isPresent()) {
                profitAndLossRepository.delete(year);
                inBoth.add(FinancialYear.parse(year.getFinancialYear()));
            } else {
                year.setAccountHolderId(moved.toId());
                profitAndLossRepository.save(year);
            }
        }
        holderYearRefold.refold(moved.email(), moved.toId(), inBoth);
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
