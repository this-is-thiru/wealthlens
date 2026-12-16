package com.thiru.wealthlens.corporate.repository;

import com.thiru.wealthlens.corporate.dto.enums.StagedCorporateActionStatus;
import com.thiru.wealthlens.corporate.entity.StagedCorporateActionEntity;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StagedCorporateActionRepository extends JpaRepository<StagedCorporateActionEntity, String> {

    Page<StagedCorporateActionEntity> findByStatus(StagedCorporateActionStatus status, Pageable pageable);

    /** Reads the row with a write lock so two decisions on it run one after the other (W-579). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM StagedCorporateActionEntity s WHERE s.id = :id")
    Optional<StagedCorporateActionEntity> findForDecision(@Param("id") String id);

    boolean existsBySourceExchangeAndStockCodeAndExDateAndRawPurpose(
            String sourceExchange, String stockCode, LocalDate exDate, String rawPurpose);

    boolean existsBySourceExchangeAndStockCodeAndExDateIsNullAndRawPurpose(
            String sourceExchange, String stockCode, String rawPurpose);

    /**
     * Whether the source row is already staged (promoted or rejected included); branches on null ex-date so PostgreSQL
     * never sees an untyped {@code :exDate IS NULL} parameter (W-571).
     */
    default boolean existsSource(String sourceExchange, String stockCode, LocalDate exDate, String rawPurpose) {
        return exDate == null
                ? existsBySourceExchangeAndStockCodeAndExDateIsNullAndRawPurpose(sourceExchange, stockCode, rawPurpose)
                : existsBySourceExchangeAndStockCodeAndExDateAndRawPurpose(sourceExchange, stockCode, exDate, rawPurpose);
    }
}
