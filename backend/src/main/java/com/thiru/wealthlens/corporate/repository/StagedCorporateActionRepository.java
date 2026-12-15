package com.thiru.wealthlens.corporate.repository;

import com.thiru.wealthlens.corporate.dto.enums.StagedCorporateActionStatus;
import com.thiru.wealthlens.corporate.entity.StagedCorporateActionEntity;
import java.time.LocalDate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StagedCorporateActionRepository extends JpaRepository<StagedCorporateActionEntity, String> {

    Page<StagedCorporateActionEntity> findByStatus(StagedCorporateActionStatus status, Pageable pageable);

    /** Whether the source row is already staged (promoted or rejected included); explicit so a null ex-date matches (W-540q2). */
    @Query("SELECT COUNT(s) > 0 FROM StagedCorporateActionEntity s WHERE s.sourceExchange = :sourceExchange"
            + " AND s.stockCode = :stockCode AND ((:exDate IS NULL AND s.exDate IS NULL) OR s.exDate = :exDate)"
            + " AND s.rawPurpose = :rawPurpose")
    boolean existsSource(@Param("sourceExchange") String sourceExchange, @Param("stockCode") String stockCode,
                         @Param("exDate") LocalDate exDate, @Param("rawPurpose") String rawPurpose);
}
