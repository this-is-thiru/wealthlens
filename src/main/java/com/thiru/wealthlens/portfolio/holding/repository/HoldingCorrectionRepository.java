package com.thiru.wealthlens.portfolio.holding.repository;

import com.thiru.wealthlens.portfolio.holding.entity.HoldingCorrectionEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDateTime;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public interface HoldingCorrectionRepository extends JpaRepository<HoldingCorrectionEntity, String> {

    /** Each narrowing parameter holds for every row while it is null (W-727); a null time is cast, since PostgreSQL cannot tell its type alone. */
    String KEPT = " AND (:stockCode IS NULL OR c.stockCode = :stockCode)"
            + " AND (:brokerName IS NULL OR c.brokerName = :brokerName)"
            + " AND (:accountHolderId IS NULL OR c.accountHolderId = :accountHolderId)"
            + " AND (CAST(:madeFrom AS LocalDateTime) IS NULL OR c.auditMetadata.createdAt >= :madeFrom)"
            + " AND (CAST(:madeBefore AS LocalDateTime) IS NULL OR c.auditMetadata.createdAt < :madeBefore)";

    /** One user's corrections, newest first; a row stored before creation times were written comes last of the new ones. */
    @Query(value = "SELECT c FROM HoldingCorrectionEntity c WHERE c.email = :email" + KEPT
            + " ORDER BY c.auditMetadata.createdAt DESC NULLS LAST, c.id DESC",
            countQuery = "SELECT COUNT(c) FROM HoldingCorrectionEntity c WHERE c.email = :email" + KEPT)
    Page<HoldingCorrectionEntity> pageForEmail(@Param("email") String email, @Param("stockCode") String stockCode,
            @Param("brokerName") BrokerName brokerName, @Param("accountHolderId") String accountHolderId,
            @Param("madeFrom") LocalDateTime madeFrom, @Param("madeBefore") LocalDateTime madeBefore, Pageable pageable);

    @Transactional
    void deleteByEmail(String email);

    long deleteByEmailAndAccountHolderIdAndBrokerName(String email, String accountHolderId, BrokerName brokerName);

    /** Moves every row naming a merged holder to the one it was merged into (W-750, {@code AccountHolderMoved}). */
    @Modifying
    @Query("UPDATE HoldingCorrectionEntity r SET r.accountHolderId = :toId WHERE r.email = :email AND r.accountHolderId = :fromId")
    int moveHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId);
}
