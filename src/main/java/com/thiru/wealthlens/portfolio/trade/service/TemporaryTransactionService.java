package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.repository.LastlyPerformedCorporateActionRepo;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The due and performed corporate actions a trade, a movement or a transfer meets. Since W-540d3c no trade is held back for one: the
 * due actions are applied first. Class-level @{@link Transactional} ensures single-method writes are atomic.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class TemporaryTransactionService {

    private final ImportFileReads importFileReads;
    private final PendingTradeRepository pendingTradeRepository;
    private final AppliedCorporateActionRepository appliedCorporateActionRepository;
    private final LastlyPerformedCorporateActionRepo lastlyPerformedCorporateActionRepo;

    /**
     * The splits, bonuses and demergers not yet performed for this user and broker and due on or before {@code txnDate}, in the
     * order they apply: boundary, then priority (W-540e3 E1, E2, R-6).
     * Applied before the trade is recorded instead of holding it back (W-540d3c). An action with no ex-date uses its record date as
     * its boundary (W-556, E4), so only trades on or after it are refused until the ex-date is added.
     */
    public List<CorporateActionEntity> dueActions(UserMail userMail, String stockCode, LocalDate txnDate, BrokerName brokerName) {
        List<CorporateActionEntity> reached = importFileReads.actions(stockCode, CorporateActionType.FILTERABLE_CORPORATE_ACTIONS)
                .stream().filter(action -> !boundaryOf(action).isAfter(txnDate)).toList();
        Set<String> performed = appliedCorporateActionRepository.appliedAmong(reached, userMail.getEmail(), brokerName);
        return reached.stream().filter(action -> !performed.contains(action.getId()))
                .sorted(Comparator.comparing(TemporaryTransactionService::boundaryOf,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparingInt(CorporateActionEntity::getPriority))
                .toList();
    }

    /** The date an action is due by: its ex-date, or its record date when it has none (W-556; V49's COALESCE). */
    private static LocalDate boundaryOf(CorporateActionEntity action) {
        return action.getExDate() != null ? action.getExDate() : action.getRecordDate();
    }

    /**
     * The splits, bonuses and demergers of {@code stockCode} whose ex-date is after {@code tradeDate} and which are already
     * performed for this user and broker, oldest first (W-540e3 E3; W-440c1, D-1057 C13a): a trade on {@code tradeDate} comes
     * before the boundary, so its key is rebuilt to take them, or the trade is refused.
     */
    public List<CorporateActionEntity> performedActionsAfter(UserMail userMail, String stockCode, LocalDate tradeDate,
                                                             BrokerName brokerName) {
        List<CorporateActionEntity> later = importFileReads.actions(stockCode, CorporateActionType.FILTERABLE_CORPORATE_ACTIONS)
                .stream().filter(action -> action.getExDate() != null && action.getExDate().isAfter(tradeDate)).toList();
        Set<String> performed = appliedCorporateActionRepository.appliedAmong(later, userMail.getEmail(), brokerName);
        return later.stream().filter(action -> performed.contains(action.getId()))
                .sorted(Comparator.comparing(CorporateActionEntity::getExDate)).toList();
    }

    /**
     * Refuses a movement or transfer when a corporate action due on or before its date is still unperformed (W-576), naming
     * the action and the broker so the caller can perform it there first, even where nothing is held yet.
     */
    public static void requireNoBlockingAction(List<CorporateActionEntity> due, BrokerName brokerName, String stockCode,
                                               LocalDate date, String operation) {
        if (due.isEmpty()) {
            return;
        }
        String named = due.stream()
                .map(action -> action.getType() + " " + action.getId() + " of " + boundaryOf(action))
                .collect(Collectors.joining(", "));
        throw new BadRequestException("A corporate action " + named + " due on or before " + date + " for " + stockCode
                + " has not been performed at " + brokerName + "; perform it there before recording the " + operation);
    }

    public void deleteTemporaryTransaction(UserMail userMail) {
        appliedCorporateActionRepository.deleteByEmail(userMail.getEmail());
        lastlyPerformedCorporateActionRepo.deleteByEmail(userMail.getEmail());
        log.info("Deleted applied corporate actions for user: {}", userMail.getEmail());
        pendingTradeRepository.deleteByEmailAndStatusAndReasonCode(
                userMail.getEmail(), PendingTradeStatus.PENDING, PendingReasonCode.AWAITING_CORPORATE_ACTION);
    }
}
