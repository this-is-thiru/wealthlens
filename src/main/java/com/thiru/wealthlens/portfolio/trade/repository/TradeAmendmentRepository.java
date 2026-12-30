package com.thiru.wealthlens.portfolio.trade.repository;

import com.thiru.wealthlens.portfolio.trade.dto.enums.AmendmentKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.entity.TradeAmendmentEntity;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TradeAmendmentRepository extends JpaRepository<TradeAmendmentEntity, String> {

    /** Each narrowing parameter holds for every row while it is null; it reads the trade corrected, since a correction names it by id alone. */
    String KEPT = " FROM TradeAmendmentEntity a LEFT JOIN TransactionEntity t ON t.id = a.transactionId WHERE a.email = :email"
            + " AND (:stockCode IS NULL OR t.stockCode = :stockCode)"
            + " AND (:brokerName IS NULL OR t.brokerName = :brokerName)"
            + " AND (:accountHolderId IS NULL OR t.accountHolderId = :accountHolderId)";

    /** One user's corrections, newest first (W-916). */
    @Query(value = "SELECT a" + KEPT + " ORDER BY a.auditMetadata.createdAt DESC", countQuery = "SELECT COUNT(a)" + KEPT)
    Page<TradeAmendmentEntity> pageForEmail(@Param("email") String email, @Param("stockCode") String stockCode,
            @Param("brokerName") BrokerName brokerName, @Param("accountHolderId") String accountHolderId, Pageable pageable);

    List<TradeAmendmentEntity> findByEmailAndTransactionId(String email, String transactionId);

    List<TradeAmendmentEntity> findByEmailAndKindAndTransactionIdIn(String email, AmendmentKind kind, Collection<String> transactionIds);

    boolean existsByEmailAndTransactionIdAndKind(String email, String transactionId, AmendmentKind kind);

    void deleteByEmail(String email);

    long deleteByEmailAndTransactionIdIn(String email, Collection<String> transactionIds);
}
