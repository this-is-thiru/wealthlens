package com.thiru.wealthlens.portfolio.service;
import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.corporate.repository.LastlyPerformedCorporateActionRepo;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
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
 * Holds transactions that are blocked by a pending corporate action, to be
 * redriven after the action is processed. Class-level @{@link Transactional}
 * ensures single-method writes are atomic (PostgreSQL's transaction).
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class TemporaryTransactionService {

    private static final int ONE = 1;

    private final CorporateActionRepository corporateActionRepository;
    private final TransactionRepository transactionRepository;
    private final LastlyPerformedCorporateActionRepo lastlyPerformedCorporateActionRepo;
    private final PortfolioRepository portfolioRepository;

    /**
     * Holds the trade back as {@code TEMPORARY} when a corporate action blocks it, recording the flow that received it
     * so its redrive records it the same way (W-270).
     *
     * @return the temporary's id, or {@code null} when nothing blocks the trade
     */
    public String filterOutTransaction(UserMail userMail, AssetRequest assetRequest, TradeFlow tradeFlow) {
        LocalDate txnDate = assetRequest.getTransactionDate();
        if (anyCorporateActionToPerform(userMail, assetRequest.getStockCode(), txnDate, assetRequest.getBrokerName())) {
            if (assetRequest.getTempTransactionId() != null) {
                // A redrive's trade is already a temporary: it stays as it is, and no second one is stored (W-470 C2)
                return assetRequest.getTempTransactionId();
            }
            TransactionEntity entity = assetRequest.asTransaction();
            entity.setStatus(TransactionStatus.TEMPORARY);
            entity.setTradeFlow(tradeFlow);
            entity.setAssetRequest(assetRequest);
            entity.setEmail(userMail.getEmail());
            TransactionEntity saved = transactionRepository.save(entity);
            return saved.getId();
        }
        return null;
    }

    public List<TransactionEntity> getAllTemporaryTransactions(UserMail userMail) {
        return transactionRepository.findByEmailAndStatusInTradeOrder(userMail.getEmail(), TransactionStatus.TEMPORARY);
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

    public void deleteTemporaryTransaction(UserMail userMail) {
        lastlyPerformedCorporateActionRepo.deleteByEmail(userMail.getEmail());
        log.info("Deleted lastly performed corporate actions for user: {}", userMail.getEmail());
        transactionRepository.deleteByEmailAndStatus(userMail.getEmail(), TransactionStatus.TEMPORARY);
    }

    public List<TransactionEntity> findTempTransactionsBefore(String email, String stockCode, AssetType assetType, LocalDate recordDate) {
        return transactionRepository.findByEmailAndStatusAndStockCodeAndAssetTypeAndTransactionDateBefore(
                email, TransactionStatus.TEMPORARY, stockCode, assetType, recordDate);
    }

    public List<TransactionEntity> findTempTransactionsAfter(String email, String stockCode, AssetType assetType, LocalDate recordDate) {
        return transactionRepository.findByEmailAndStatusAndStockCodeAndAssetTypeAndTransactionDateAfterOrderByTransactionDateAsc(
                email, TransactionStatus.TEMPORARY, stockCode, assetType, recordDate);
    }

    private static LocalDate getQuarterStart(LocalDate transactionDate) {
        int year = transactionDate.getYear();
        Month quarterStartMonth = transactionDate.getMonth().firstMonthOfQuarter();
        return LocalDate.of(year, quarterStartMonth, ONE);
    }
}
