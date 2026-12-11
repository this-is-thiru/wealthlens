package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.corporate.repository.LastlyPerformedCorporateActionRepo;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeSource;
import com.thiru.wealthlens.portfolio.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus;
import com.thiru.wealthlens.portfolio.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.PendingTradeRepository;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.LocalDate;
import java.time.Month;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Holds transactions that are blocked by a pending corporate action, to be redriven after the action is processed, stored in
 * {@code portfolio.pending_trades} since W-540b1 (C1). Class-level @{@link Transactional} ensures single-method writes are atomic.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class TemporaryTransactionService {

    private static final int ONE = 1;
    private static final String AWAITING_CA_REASON = "Waiting for a corporate action to be performed before recording";

    private final CorporateActionRepository corporateActionRepository;
    private final PendingTradeRepository pendingTradeRepository;
    private final LastlyPerformedCorporateActionRepo lastlyPerformedCorporateActionRepo;
    private final PortfolioRepository portfolioRepository;

    /**
     * Holds the trade back in {@code portfolio.pending_trades} when a corporate action blocks it, recording the flow that received
     * it so its redrive records it the same way (W-270, W-540b1).
     *
     * @return the pending trade's id, or {@code null} when nothing blocks the trade
     */
    public String filterOutTransaction(UserMail userMail, AssetRequest assetRequest, TradeFlow tradeFlow) {
        LocalDate txnDate = assetRequest.getTransactionDate();
        if (anyCorporateActionToPerform(userMail, assetRequest.getStockCode(), txnDate, assetRequest.getBrokerName())) {
            if (assetRequest.getTempTransactionId() != null) {
                // A redrive's trade is already pending: it stays as it is, and no second one is stored (W-470 C2)
                return assetRequest.getTempTransactionId();
            }
            PendingTradeEntity pending = new PendingTradeEntity();
            pending.setEmail(userMail.getEmail());
            pending.setStatus(PendingTradeStatus.PENDING);
            pending.setReasonCode(PendingReasonCode.AWAITING_CORPORATE_ACTION);
            pending.setReason(AWAITING_CA_REASON);
            pending.setSource(isImported(assetRequest) ? HeldTradeSource.BROKER_IMPORT : HeldTradeSource.BY_HAND);
            pending.setTradeFlow(tradeFlow);
            pending.setIdempotencyKey(assetRequest.getIdempotencyKey());
            pending.setStockCode(assetRequest.getStockCode());
            pending.setStockName(assetRequest.getStockName());
            pending.setAssetType(assetRequest.getAssetType());
            pending.setBrokerName(assetRequest.getBrokerName());
            pending.setAccountHolderId(assetRequest.getAccountHolderId());
            pending.setTransactionType(assetRequest.getTransactionType());
            pending.setQuantity(assetRequest.getQuantity());
            pending.setPrice(assetRequest.getPrice());
            pending.setTransactionDate(assetRequest.getTransactionDate());
            pending.setExecutedAt(assetRequest.getOrderExecutionDateTime());
            pending.setAssetRequest(assetRequest);
            return pendingTradeRepository.save(pending).getId();
        }
        return null;
    }

    private static boolean isImported(AssetRequest request) {
        return request.getIdempotencyKey() != null && request.getIdempotencyKey().startsWith(HeldTradeService.IMPORT_KEY_PREFIX);
    }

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
        LocalDate quarterStart = getQuarterStart(txnDate);
        List<CorporateActionEntity> corporateActions = corporateActionRepository
                .findByStockCodeAndTypeInAndRecordDateBetween(stockCode, CorporateActionType.FILTERABLE_CORPORATE_ACTIONS, quarterStart, txnDate);

        for (CorporateActionEntity corporateAction : corporateActions) {
            if (isCorporateActionToPerform(userMail, corporateAction, brokerName)) {
                return true;
            }
        }
        List<CorporateActionEntity> earlier = corporateActionRepository.findByStockCodeAndTypeInAndRecordDateBefore(
                stockCode, CorporateActionType.FILTERABLE_CORPORATE_ACTIONS, quarterStart);
        for (CorporateActionEntity corporateAction : earlier) {
            if (isCorporateActionToPerform(userMail, corporateAction, brokerName)
                    && reachesHeldLots(userMail, corporateAction, brokerName)) {
                return true;
            }
        }
        return false;
    }

    private boolean reachesHeldLots(UserMail userMail, CorporateActionEntity corporateAction, BrokerName brokerName) {
        return portfolioRepository.findByEmailAndStockCodeAndTransactionDateBefore(userMail.getEmail(),
                        corporateAction.getStockCode(), corporateAction.getRecordDate()).stream()
                .anyMatch(lot -> lot.getBrokerName() == brokerName);
    }

    /**
     * A split, bonus or demerger of {@code stockCode} whose record date is after {@code tradeDate} and which is already performed for
     * this user and broker (W-440c1, D-1057 C13a): a lot bought on {@code tradeDate} and recorded now would miss it, since a
     * performed action holds no trade back.
     */
    public Optional<CorporateActionEntity> performedActionAfter(UserMail userMail, String stockCode, LocalDate tradeDate,
                                                                BrokerName brokerName) {
        return corporateActionRepository.findByStockCodeAndTypeIn(stockCode, CorporateActionType.FILTERABLE_CORPORATE_ACTIONS).stream()
                .filter(action -> action.getRecordDate().isAfter(tradeDate))
                .filter(action -> !isCorporateActionToPerform(userMail, action, brokerName))
                .min(Comparator.comparing(CorporateActionEntity::getRecordDate));
    }

    public boolean isCorporateActionToPerform(UserMail userMail, CorporateActionEntity corporateAction, BrokerName brokerName) {
        String stockCode = corporateAction.getStockCode();
        CorporateActionType actionType = corporateAction.getType();
        AssetType assetType = corporateAction.getAssetType();

        var lastlyPerformedActionOptional = lastlyPerformedCorporateActionRepo
                .findLastPerformedCA(userMail.getEmail(), stockCode, assetType, actionType, brokerName);
        var nextDayOfActionDay = lastlyPerformedActionOptional.map(lpa -> lpa.getActionDate().plusDays(1));

        if (nextDayOfActionDay.isPresent() && corporateAction.getExDate().isBefore(nextDayOfActionDay.get())) {
            return false;
        }
        return true;
    }

    public void removeTemporary(String temporaryId) {
        pendingTradeRepository.deleteById(temporaryId);
    }

    public void deleteTemporaryTransaction(UserMail userMail) {
        lastlyPerformedCorporateActionRepo.deleteByEmail(userMail.getEmail());
        log.info("Deleted lastly performed corporate actions for user: {}", userMail.getEmail());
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
