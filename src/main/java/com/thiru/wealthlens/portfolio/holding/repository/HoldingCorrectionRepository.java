package com.thiru.wealthlens.portfolio.holding.repository;

import com.thiru.wealthlens.portfolio.holding.entity.HoldingCorrectionEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public interface HoldingCorrectionRepository extends JpaRepository<HoldingCorrectionEntity, String> {

    /** One user's corrections, newest first; a row stored before creation times were written comes last of the new ones. */
    @Query(value = "SELECT c FROM HoldingCorrectionEntity c WHERE c.email = :email"
            + " ORDER BY c.auditMetadata.createdAt DESC NULLS LAST, c.id DESC",
            countQuery = "SELECT COUNT(c) FROM HoldingCorrectionEntity c WHERE c.email = :email")
    Page<HoldingCorrectionEntity> pageForEmail(@Param("email") String email, Pageable pageable);

    @Transactional
    void deleteByEmail(String email);

    long deleteByEmailAndAccountHolderIdAndBrokerName(String email, String accountHolderId, BrokerName brokerName);
}
