package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.dto.StockLastTrade;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface TransactionRepository extends JpaRepository<TransactionEntity, String>, JpaSpecificationExecutor<TransactionEntity> {

    List<TransactionEntity> findByEmail(String email);

    Page<TransactionEntity> findByEmail(String email, Pageable pageable);

    List<TransactionEntity> findByEmailAndStockCodeAndTransactionDateBefore(String email, String stockCode, LocalDate transactionDate);

    List<TransactionEntity> findByStockCode(String stockCode);

    List<TransactionEntity> findByEmailAndStockCodeAndBrokerNameAndTransactionDateBeforeOrderByTransactionDateDesc(String email, String stockCode, BrokerName brokerName, LocalDate transactionDate);

    @Transactional
    void deleteByEmail(String email);

    /**
     * The latest trade date per stock for one broker and holder (W-355a), of trades applied to lots: a temporary one, held behind a
     * corporate action, is not yet in the lots, nor is a failed one. A trade stored before statuses were written has none.
     */
    @Query("SELECT new com.thiru.wealthlens.portfolio.dto.StockLastTrade(t.stockCode, MAX(t.transactionDate)) FROM TransactionEntity t"
            + " WHERE t.email = :email AND t.brokerName = :brokerName AND t.accountHolderId = :accountHolderId"
            + " AND (t.status IS NULL OR t.status = com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus.PROCESSED)"
            + " GROUP BY t.stockCode")
    List<StockLastTrade> findLastTradeDates(@Param("email") String email, @Param("brokerName") BrokerName brokerName,
            @Param("accountHolderId") String accountHolderId);

    /** Trades applied to lots after a day, for one broker and holder, oldest first (W-355a); applied as {@link #findLastTradeDates}. */
    @Query("SELECT t.transactionDate FROM TransactionEntity t WHERE t.email = :email AND t.brokerName = :brokerName"
            + " AND t.accountHolderId = :accountHolderId AND t.transactionDate > :day"
            + " AND (t.status IS NULL OR t.status = com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus.PROCESSED)"
            + " ORDER BY t.transactionDate ASC")
    List<LocalDate> findTradeDatesAfter(@Param("email") String email, @Param("brokerName") BrokerName brokerName,
            @Param("accountHolderId") String accountHolderId, @Param("day") LocalDate day);

    Optional<TransactionEntity> findByEmailAndSourceTempTransactionId(String email, String sourceTempTransactionId);

    /**
     * One user's trades of a status in the order they were made: trade date, then arrival, then id — so a redrive records a buy
     * before the sale it sells (W-469). A row stored before creation times were written comes first of its day.
     */
    @Query("SELECT t FROM TransactionEntity t WHERE t.email = :email AND t.status = :status"
            + " ORDER BY t.transactionDate ASC, t.auditMetadata.createdAt ASC NULLS FIRST, t.id ASC")
    List<TransactionEntity> findByEmailAndStatusInTradeOrder(@Param("email") String email, @Param("status") TransactionStatus status);

    List<TransactionEntity> findByEmailAndStatusAndStockCodeAndAssetTypeAndTransactionDateBefore(
            String email, TransactionStatus status, String stockCode, AssetType assetType, LocalDate date);

    List<TransactionEntity> findByEmailAndStatusAndStockCodeAndAssetTypeAndTransactionDateAfterOrderByTransactionDateAsc(
            String email, TransactionStatus status, String stockCode, AssetType assetType, LocalDate date);

    @Transactional
    void deleteByEmailAndStatus(String email, TransactionStatus status);

    Optional<TransactionEntity> findByEmailAndIdempotencyKey(String email, String idempotencyKey);

    List<TransactionEntity> findByEmailAndBrokerNameAndAccountHolderIdAndStockCodeAndTransactionTypeAndTransactionDate(String email,
            BrokerName brokerName, String accountHolderId, String stockCode, TransactionType transactionType, LocalDate transactionDate);

    Optional<TransactionEntity> findFirstByEmailAndTradeFingerprintAndSubmittedAtAfterOrderBySubmittedAtDesc(
            String email, String tradeFingerprint, LocalDateTime submittedAfter);

    /** Moves every row naming a merged holder to the one it was merged into (W-502a, {@code AccountHolderMoved}). */
    @Modifying
    @Query("UPDATE TransactionEntity r SET r.accountHolderId = :toId WHERE r.email = :email AND r.accountHolderId = :fromId")
    int moveHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId);

    /**
     * Moves the transactions entered as OUTSOURCED from one holder to another (W-505a, D-1276 C1a). The type is no field since
     * W-505b (C4a), so this reads the column; both go with W-507.
     */
    @Modifying
    @Query(value = "UPDATE portfolio.transactions SET account_holder_id = :toId WHERE email = :email AND account_holder_id = :fromId"
            + " AND account_type = 'OUTSOURCED'", nativeQuery = true)
    int moveOutsourcedHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId);

    /** The ids of one holder's transactions entered as OUTSOURCED (W-505a, D-1276 C1a; the column read, W-505b C4a; W-507). */
    @Query(value = "SELECT id FROM portfolio.transactions WHERE email = :email AND account_holder_id = :holderId"
            + " AND account_type = 'OUTSOURCED'", nativeQuery = true)
    List<String> findOutsourcedIds(@Param("email") String email, @Param("holderId") String holderId);
}
