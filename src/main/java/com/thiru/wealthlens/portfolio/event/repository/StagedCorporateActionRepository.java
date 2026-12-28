package com.thiru.wealthlens.portfolio.event.repository;

import com.thiru.wealthlens.portfolio.event.dto.StagedSourceKey;
import com.thiru.wealthlens.portfolio.event.dto.enums.StagedCorporateActionStatus;
import com.thiru.wealthlens.portfolio.event.entity.StagedCorporateActionEntity;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StagedCorporateActionRepository extends JpaRepository<StagedCorporateActionEntity, String> {

    Page<StagedCorporateActionEntity> findByStatus(StagedCorporateActionStatus status, Pageable pageable);

    long countByStatus(StagedCorporateActionStatus status);

    /** Reads the row with a write lock so two decisions on it run one after the other (W-579). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM StagedCorporateActionEntity s WHERE s.id = :id")
    Optional<StagedCorporateActionEntity> findForDecision(@Param("id") String id);

    /** Every row of an exchange already staged, promoted and rejected ones included, in one read (W-540q7). */
    @Query("SELECT new com.thiru.wealthlens.portfolio.event.dto.StagedSourceKey(s.exchangeCode, s.exDate, s.rawPurpose)"
            + " FROM StagedCorporateActionEntity s WHERE s.sourceExchange = :sourceExchange")
    List<StagedSourceKey> findSourceKeys(@Param("sourceExchange") String sourceExchange);
}
