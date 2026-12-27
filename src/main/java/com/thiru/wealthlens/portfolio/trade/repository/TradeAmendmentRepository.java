package com.thiru.wealthlens.portfolio.trade.repository;

import com.thiru.wealthlens.portfolio.trade.dto.enums.AmendmentKind;
import com.thiru.wealthlens.portfolio.trade.entity.TradeAmendmentEntity;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TradeAmendmentRepository extends JpaRepository<TradeAmendmentEntity, String> {

    Page<TradeAmendmentEntity> findByEmailOrderByAuditMetadataCreatedAtDesc(String email, Pageable pageable);

    List<TradeAmendmentEntity> findByEmailAndTransactionId(String email, String transactionId);

    List<TradeAmendmentEntity> findByEmailAndKind(String email, AmendmentKind kind);

    boolean existsByEmailAndTransactionIdAndKind(String email, String transactionId, AmendmentKind kind);

    void deleteByEmail(String email);

    long deleteByEmailAndTransactionIdIn(String email, Collection<String> transactionIds);
}
