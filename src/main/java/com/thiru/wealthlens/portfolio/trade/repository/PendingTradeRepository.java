package com.thiru.wealthlens.portfolio.trade.repository;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.trade.dto.PendingReasonCount;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingReasonCode;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PendingTradeRepository extends JpaRepository<PendingTradeEntity, String> {

    @Query("SELECT p.id FROM PendingTradeEntity p WHERE p.email = :email AND p.stockCode = :stockCode AND p.status = :status"
            + " ORDER BY p.transactionDate ASC, p.executedAt ASC, p.fileRow ASC, p.id ASC")
    List<String> findIdsByEmailAndStockCodeAndStatus(@Param("email") String email, @Param("stockCode") String stockCode,
                                                     @Param("status") PendingTradeStatus status);

    long countByEmailAndStatusAndReasonCodeIn(String email, PendingTradeStatus status, Collection<PendingReasonCode> reasonCodes);

    @Query("SELECT new com.thiru.wealthlens.portfolio.trade.dto.PendingReasonCount(p.reasonCode, COUNT(p),"
            + " SUM(p.quantity * p.price)) FROM PendingTradeEntity p"
            + " WHERE p.email = :email AND p.status = :status GROUP BY p.reasonCode ORDER BY p.reasonCode")
    List<PendingReasonCount> countByReason(@Param("email") String email, @Param("status") PendingTradeStatus status);

    boolean existsByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndStatusAndReasonCodeIn(
            String email, String stockCode, BrokerName brokerName, String accountHolderId,
            PendingTradeStatus status, Collection<PendingReasonCode> reasonCodes);

    boolean existsByEmailAndStockCodeAndBrokerNameAndStatusAndReasonCodeIn(
            String email, String stockCode, BrokerName brokerName,
            PendingTradeStatus status, Collection<PendingReasonCode> reasonCodes);

    boolean existsByEmailAndIdempotencyKeyAndStatusIn(String email, String idempotencyKey, Collection<PendingTradeStatus> statuses);

    Optional<PendingTradeEntity> findByEmailAndIdempotencyKeyAndStatus(
            String email, String idempotencyKey, PendingTradeStatus status);

    @Query("SELECT p.idempotencyKey FROM PendingTradeEntity p WHERE p.email = :email"
            + " AND p.idempotencyKey IN :keys AND p.status IN :statuses")
    List<String> findIdempotencyKeys(@Param("email") String email, @Param("keys") Collection<String> keys,
            @Param("statuses") Collection<PendingTradeStatus> statuses);

    Optional<PendingTradeEntity> findByIdAndEmail(String id, String email);

    List<PendingTradeEntity> findByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndStatusAndReasonCodeInOrderByExecutedAtAscFileRowAsc(
            String email, String stockCode, BrokerName brokerName, String accountHolderId,
            PendingTradeStatus status, Collection<PendingReasonCode> reasonCodes);

    List<PendingTradeEntity> findByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndStatusOrderByExecutedAtAscFileRowAsc(
            String email, String stockCode, BrokerName brokerName, String accountHolderId, PendingTradeStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<PendingTradeEntity> findLockedByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndStatusOrderByExecutedAtAscFileRowAsc(
            String email, String stockCode, BrokerName brokerName, String accountHolderId, PendingTradeStatus status);

    Page<PendingTradeEntity> findByEmailAndStatusAndReasonCodeIn(
            String email, PendingTradeStatus status, Collection<PendingReasonCode> reasonCodes, Pageable pageable);

    /** What the held rows of every user call the instruments not on file, each once (W-650d). */
    @Query("SELECT DISTINCT p.stockCode FROM PendingTradeEntity p WHERE p.status = :status AND p.instrumentKind = :kind ORDER BY p.stockCode")
    List<String> findUnknownInstruments(@Param("status") PendingTradeStatus status, @Param("kind") InstrumentAliasKind kind);

    Page<PendingTradeEntity> findByEmailAndStatus(String email, PendingTradeStatus status, Pageable pageable);

    List<PendingTradeEntity> findByEmailAndGroupIdOrderByExecutedAtAscFileRowAsc(String email, String groupId);

    @Query("SELECT p FROM PendingTradeEntity p WHERE p.email = :email AND p.status = :status"
            + " ORDER BY p.transactionDate ASC, p.executedAt ASC, p.fileRow ASC, p.id ASC")
    List<PendingTradeEntity> findByEmailAndStatusInOrder(
            @Param("email") String email, @Param("status") PendingTradeStatus status);

    @Query("SELECT p FROM PendingTradeEntity p WHERE p.email = :email AND p.status = :status AND p.reasonCode = :reasonCode"
            + " ORDER BY p.transactionDate ASC, p.executedAt ASC, p.id ASC")
    List<PendingTradeEntity> findByEmailAndStatusAndReasonCodeInTradeOrder(
            @Param("email") String email,
            @Param("status") PendingTradeStatus status,
            @Param("reasonCode") PendingReasonCode reasonCode);

    @Query("SELECT p FROM PendingTradeEntity p WHERE p.status = :status AND p.reasonCode = :reasonCode"
            + " ORDER BY p.transactionDate ASC, p.executedAt ASC, p.fileRow ASC, p.id ASC")
    List<PendingTradeEntity> findByStatusAndReasonCodeInTradeOrder(
            @Param("status") PendingTradeStatus status,
            @Param("reasonCode") PendingReasonCode reasonCode);

    List<PendingTradeEntity> findByStockCode(String stockCode);

    void deleteByEmail(String email);

    long deleteByEmailAndAccountHolderIdAndBrokerName(String email, String accountHolderId, BrokerName brokerName);

    void deleteByEmailAndStatusAndReasonCode(String email, PendingTradeStatus status, PendingReasonCode reasonCode);

    @Modifying
    @Query("UPDATE PendingTradeEntity p SET p.accountHolderId = :toId WHERE p.email = :email AND p.accountHolderId = :fromId")
    int moveHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId);
}
