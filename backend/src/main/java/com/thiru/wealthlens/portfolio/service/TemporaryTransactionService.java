package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.corporate.repository.LastlyPerformedCorporateActionRepo;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus;
import com.thiru.wealthlens.portfolio.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.PendingTradeRepository;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The trades held back for a corporate action before W-540d3c, kept in {@code portfolio.pending_trades} (W-540b1, C1) until they
 * are redriven, and the due and performed actions a trade meets. Since W-540d3c no trade is held back: the due actions are applied
 * first. Class-level @{@link Transactional} ensures single-method writes are atomic.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class TemporaryTransactionService {

    private static final int ONE = 1;

    private final CorporateActionRepository corporateActionRepository;
    private final PendingTradeRepository pendingTradeRepository;
    private final AppliedCorporateActionRepository appliedCorporateActionRepository;
    private final LastlyPerformedCorporateActionRepo lastlyPerformedCorporateActionRepo;
    private final PortfolioRepository portfolioRepository;

    public List<TransactionEntity> getAllTemporaryTransactions(UserMail userMail) {
        return pendingTradeRepository.findByEmailAndStatusAndReasonCodeInTradeOrder(
                        userMail.getEmail(), PendingTradeStatus.PENDING, PendingReasonCode.AWAITING_CORPORATE_ACTION)
                .stream().map(TemporaryTransactionService::asTemporaryTransaction).toList();
    }

    public boolean hasTemporaryTransactions(UserMail userMail) {
        return !getAllTemporaryTransactions(userMail).isEmpty();
    }

    public boolean filterOutTransaction(UserMail userMail, AssetRequest assetRequest, boolean checkCorporateAction) {
        if (!checkCorporateAction) {
            return false;
        }
        LocalDate txnDate = assetRequest.getTransactionDate();
        return anyCorporateActionToPerform(userMail, assetRequest.getStockCode(), txnDate, assetRequest.getBrokerName());
    }

    /**
     * Whether a split, bonus or demerger not yet performed for this user and broker must be applied before a trade on
     * {@code txnDate}: one recorded in the trade's quarter up to its date, or one recorded in an earlier quarter that
     * reaches a lot the user holds with this broker — the lots it reshapes are those dated before its record date
     * (W-289, D-587 C1a). An earlier one that reaches nothing held does not hold the trade.
     */
    public boolean anyCorporateActionToPerform(UserMail userMail, String stockCode, LocalDate txnDate, BrokerName brokerName) {
        return !dueActions(userMail, stockCode, txnDate, brokerName).isEmpty();
    }

    /**
     * The actions {@link #anyCorporateActionToPerform} finds, in the order they apply: record date, then priority. Applied before
     * the trade is recorded instead of holding it back (W-540d3c).
     */
    public List<CorporateActionEntity> dueActions(UserMail userMail, String stockCode, LocalDate txnDate, BrokerName brokerName) {
        LocalDate quarterStart = getQuarterStart(txnDate);
        List<CorporateActionEntity> due = new ArrayList<>(corporateActionRepository
                .findByStockCodeAndTypeInAndRecordDateBetween(stockCode, CorporateActionType.FILTERABLE_CORPORATE_ACTIONS, quarterStart, txnDate)
                .stream().filter(action -> isCorporateActionToPerform(userMail, action, brokerName)).toList());
        corporateActionRepository.findByStockCodeAndTypeInAndRecordDateBefore(
                        stockCode, CorporateActionType.FILTERABLE_CORPORATE_ACTIONS, quarterStart).stream()
                .filter(action -> isCorporateActionToPerform(userMail, action, brokerName))
                .filter(action -> reachesHeldLots(userMail, action, brokerName))
                .forEach(due::add);
        due.sort(Comparator.comparing(CorporateActionEntity::getRecordDate).thenComparingInt(CorporateActionEntity::getPriority));
        return due;
    }

    private boolean reachesHeldLots(UserMail userMail, CorporateActionEntity corporateAction, BrokerName brokerName) {
        return portfolioRepository.findByEmailAndStockCodeAndTransactionDateBefore(userMail.getEmail(),
                        corporateAction.getStockCode(), corporateAction.getRecordDate()).stream()
                .anyMatch(lot -> lot.getBrokerName() == brokerName);
    }

    /**
     * The splits, bonuses and demergers of {@code stockCode} whose record date is after {@code tradeDate} and which are already
     * performed for this user and broker, oldest first (W-440c1, D-1057 C13a; W-540d3c): a trade on {@code tradeDate} recorded now
     * comes before them, so its key is rebuilt to take them, or the trade is refused.
     */
    public List<CorporateActionEntity> performedActionsAfter(UserMail userMail, String stockCode, LocalDate tradeDate,
                                                             BrokerName brokerName) {
        return corporateActionRepository.findByStockCodeAndTypeIn(stockCode, CorporateActionType.FILTERABLE_CORPORATE_ACTIONS).stream()
                .filter(action -> action.getRecordDate().isAfter(tradeDate))
                .filter(action -> !isCorporateActionToPerform(userMail, action, brokerName))
                .sorted(Comparator.comparing(CorporateActionEntity::getRecordDate)).toList();
    }

    public boolean isCorporateActionToPerform(UserMail userMail, CorporateActionEntity corporateAction, BrokerName brokerName) {
        return !appliedCorporateActionRepository.existsByCorporateActionIdAndEmailAndBrokerName(
                corporateAction.getId(), userMail.getEmail(), brokerName);
    }

    public void removeTemporary(String temporaryId) {
        pendingTradeRepository.deleteById(temporaryId);
    }

    public void deleteTemporaryTransaction(UserMail userMail) {
        appliedCorporateActionRepository.deleteByEmail(userMail.getEmail());
        lastlyPerformedCorporateActionRepo.deleteByEmail(userMail.getEmail());
        log.info("Deleted applied corporate actions for user: {}", userMail.getEmail());
        pendingTradeRepository.deleteByEmailAndStatusAndReasonCode(
                userMail.getEmail(), PendingTradeStatus.PENDING, PendingReasonCode.AWAITING_CORPORATE_ACTION);
    }

    public List<TransactionEntity> findTempTransactionsBefore(String email, String stockCode, AssetType assetType, LocalDate recordDate) {
        return pendingTradeRepository.findByEmailAndStatusAndReasonCodeAndStockCodeAndAssetTypeAndTransactionDateBefore(
                        email, PendingTradeStatus.PENDING, PendingReasonCode.AWAITING_CORPORATE_ACTION, stockCode, assetType, recordDate)
                .stream().map(TemporaryTransactionService::asTemporaryTransaction).toList();
    }

    public List<TransactionEntity> findTempTransactionsAfter(String email, String stockCode, AssetType assetType, LocalDate recordDate) {
        return pendingTradeRepository
                .findByEmailAndStatusAndReasonCodeAndStockCodeAndAssetTypeAndTransactionDateAfterOrderByTransactionDateAsc(
                        email, PendingTradeStatus.PENDING, PendingReasonCode.AWAITING_CORPORATE_ACTION, stockCode, assetType, recordDate)
                .stream().map(TemporaryTransactionService::asTemporaryTransaction).toList();
    }

    /** Transient {@link TransactionEntity} view of an awaiting-action pending trade for legacy callers (removed in W-540m). */
    private static TransactionEntity asTemporaryTransaction(PendingTradeEntity pending) {
        AssetRequest request = pending.getAssetRequest();
        TransactionEntity entity = request != null ? request.asTransaction() : new TransactionEntity();
        entity.setId(pending.getId());
        entity.setEmail(pending.getEmail());
        entity.setStockCode(pending.getStockCode());
        entity.setStockName(pending.getStockName());
        entity.setAssetType(pending.getAssetType());
        entity.setBrokerName(pending.getBrokerName());
        entity.setAccountHolderId(pending.getAccountHolderId());
        entity.setTransactionType(pending.getTransactionType());
        entity.setQuantity(pending.getQuantity());
        entity.setPrice(pending.getPrice());
        entity.setTransactionDate(pending.getTransactionDate());
        entity.setOrderExecutionTime(pending.getExecutedAt());
        entity.setTradeFlow(pending.getTradeFlow());
        entity.setIdempotencyKey(pending.getIdempotencyKey());
        entity.setAssetRequest(request);
        entity.setStatus(TransactionStatus.TEMPORARY);
        return entity;
    }

    private static LocalDate getQuarterStart(LocalDate transactionDate) {
        int year = transactionDate.getYear();
        Month quarterStartMonth = transactionDate.getMonth().firstMonthOfQuarter();
        return LocalDate.of(year, quarterStartMonth, ONE);
    }
}
