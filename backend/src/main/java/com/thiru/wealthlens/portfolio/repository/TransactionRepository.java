package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.dto.StockLastTrade;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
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

    /**
     * One user's trades of a stock at a broker dated before a day, newest first, of trades applied to lots (W-519): a bonus copies and
     * stamps what this returns, so a temporary held behind a corporate action must not be among them. Applied as {@link #findLastTradeDates}.
     */
    @Query("SELECT t FROM TransactionEntity t WHERE t.email = :email AND t.stockCode = :stockCode AND t.brokerName = :brokerName"
            + " AND t.transactionDate < :day"
            + " AND (t.status IS NULL OR t.status = com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus.PROCESSED)"
            + " ORDER BY t.transactionDate DESC")
    List<TransactionEntity> findAppliedTradesBefore(@Param("email") String email, @Param("stockCode") String stockCode,
            @Param("brokerName") BrokerName brokerName, @Param("day") LocalDate day);

    @Transactional
    void deleteByEmail(String email);

    List<TransactionEntity> findByEmailAndAccountHolderIdAndBrokerName(String email, String accountHolderId, BrokerName brokerName);

    long deleteByEmailAndAccountHolderIdAndBrokerName(String email, String accountHolderId, BrokerName brokerName);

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

    /**
     * The first day a key held a lot (W-540o): its earliest processed, live, delivery trade not derived from an action. A split,
     * bonus or demerger before it never applied to the key. Empty when the key has no such trade.
     */
    @Query("SELECT MIN(t.transactionDate) FROM TransactionEntity t WHERE t.email = :email AND t.stockCode = :stockCode"
            + " AND t.brokerName = :brokerName AND t.accountHolderId = :accountHolderId"
            + " AND t.corporateActionType IS NULL AND t.voidedAt IS NULL"
            + " AND (t.tradeNature IS NULL OR t.tradeNature <> com.thiru.wealthlens.portfolio.dto.enums.TradeNature.INTRADAY)"
            + " AND (t.status IS NULL OR t.status = com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus.PROCESSED)")
    Optional<LocalDate> findFirstHeldTradeDate(@Param("email") String email, @Param("stockCode") String stockCode,
            @Param("brokerName") BrokerName brokerName, @Param("accountHolderId") String accountHolderId);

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

    /**
     * One user's recorded trades — processed, or stored before statuses were written — in the order they were made, as
     * {@link #findByEmailAndStatusInTradeOrder} orders them: what a holding is replayed from (W-540d1a).
     */
    @Query("SELECT t FROM TransactionEntity t WHERE t.email = :email"
            + " AND (t.status IS NULL OR t.status = com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus.PROCESSED)"
            + " ORDER BY t.transactionDate ASC, t.auditMetadata.createdAt ASC NULLS FIRST, t.id ASC")
    List<TransactionEntity> findRecordedInTradeOrder(@Param("email") String email);

    /** One user's recorded trades of the named stock codes, in the same trade order as {@link #findRecordedInTradeOrder(String)} (W-604 p3). */
    @Query("SELECT t FROM TransactionEntity t WHERE t.email = :email AND t.stockCode IN :stockCodes"
            + " AND (t.status IS NULL OR t.status = com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus.PROCESSED)"
            + " ORDER BY t.transactionDate ASC, t.auditMetadata.createdAt ASC NULLS FIRST, t.id ASC")
    List<TransactionEntity> findRecordedInTradeOrder(@Param("email") String email,
            @Param("stockCodes") Collection<String> stockCodes);

    /** Live recorded trades that precede or share an opening position's date, earliest first. */
    @Query("SELECT t FROM TransactionEntity t WHERE t.email = :email AND t.stockCode = :stockCode"
            + " AND t.brokerName IS NOT DISTINCT FROM :brokerName AND t.accountHolderId = :holderId"
            + " AND t.transactionDate <= :day AND t.voidedAt IS NULL"
            + " AND (t.status IS NULL OR t.status = com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus.PROCESSED)"
            + " ORDER BY t.transactionDate, t.id")
    List<TransactionEntity> findRecordedThrough(@Param("email") String email, @Param("stockCode") String stockCode,
            @Param("brokerName") BrokerName brokerName, @Param("holderId") String holderId, @Param("day") LocalDate day,
            Pageable pageable);

    /** The user's trades of one key, one day and one side: the candidates an offsetting trade is measured against (W-540f1). */
    List<TransactionEntity> findByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndTransactionDateAndTransactionType(
            String email, String stockCode, BrokerName brokerName, String accountHolderId, LocalDate transactionDate,
            TransactionType transactionType);

    List<TransactionEntity> findByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndTransactionDateIn(
            String email, String stockCode, BrokerName brokerName, String accountHolderId, Collection<LocalDate> dates);

    /** One holder's live, recorded intraday trades from one day to another, both included, oldest first (W-615). */
    @Query("SELECT t FROM TransactionEntity t WHERE t.email = :email AND t.accountHolderId = :accountHolderId"
            + " AND t.tradeNature = com.thiru.wealthlens.portfolio.dto.enums.TradeNature.INTRADAY AND t.voidedAt IS NULL"
            + " AND (t.status IS NULL OR t.status = com.thiru.wealthlens.portfolio.dto.enums.TransactionStatus.PROCESSED)"
            + " AND t.transactionDate BETWEEN :from AND :to ORDER BY t.transactionDate, t.stockCode, t.id")
    List<TransactionEntity> findIntradayTrades(@Param("email") String email, @Param("accountHolderId") String accountHolderId,
            @Param("from") LocalDate from, @Param("to") LocalDate to);

    /** The user's intraday rows of one key on one day: the day's squared-off pair (W-540j J2). */
    List<TransactionEntity> findByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndTransactionDateAndTradeNature(
            String email, String stockCode, BrokerName brokerName, String accountHolderId, LocalDate transactionDate,
            TradeNature tradeNature);

    @Transactional
    void deleteByEmailAndStatus(String email, TransactionStatus status);

    Optional<TransactionEntity> findByEmailAndIdempotencyKey(String email, String idempotencyKey);

    @Query("SELECT t.idempotencyKey FROM TransactionEntity t WHERE t.email = :email"
            + " AND t.idempotencyKey IN :keys")
    List<String> findIdempotencyKeys(@Param("email") String email, @Param("keys") Collection<String> keys);

    List<TransactionEntity> findByEmailAndBrokerNameAndAccountHolderIdAndStockCodeAndTransactionTypeAndTransactionDate(String email,
            BrokerName brokerName, String accountHolderId, String stockCode, TransactionType transactionType, LocalDate transactionDate);

    Optional<TransactionEntity> findFirstByEmailAndTradeFingerprintAndSubmittedAtAfterOrderBySubmittedAtDesc(
            String email, String tradeFingerprint, LocalDateTime submittedAfter);

    /** Moves every row naming a merged holder to the one it was merged into (W-502a, {@code AccountHolderMoved}). */
    @Modifying
    @Query("UPDATE TransactionEntity r SET r.accountHolderId = :toId WHERE r.email = :email AND r.accountHolderId = :fromId")
    int moveHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId);

    /** Distinct stock codes across every user's trades, ever traded (W-540q2). */
    @Query("SELECT DISTINCT t.stockCode FROM TransactionEntity t WHERE t.stockCode IS NOT NULL")
    List<String> findDistinctStockCodes();

    /** Distinct ISINs across every user's trades, ever traded (W-540q2). */
    @Query("SELECT DISTINCT t.isin FROM TransactionEntity t WHERE t.isin IS NOT NULL")
    List<String> findDistinctIsins();

}
