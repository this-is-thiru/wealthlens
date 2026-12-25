package com.thiru.wealthlens.portfolio.charges.repository;

import com.thiru.wealthlens.portfolio.charges.entity.ChargeInstrumentEntity;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChargeInstrumentRepository extends JpaRepository<ChargeInstrumentEntity, String> {

    @Query("SELECT i FROM ChargeInstrumentEntity i WHERE i.stockCode = :stockCode"
            + " AND (i.status IS NULL OR i.status <> com.thiru.wealthlens.shared.dto.enums.EntityStatus.INACTIVE)"
            + " AND i.startDate <= :transactionDate"
            + " AND (i.endDate IS NULL OR i.endDate >= :transactionDate)")
    List<ChargeInstrumentEntity> findCandidates(
            @Param("stockCode") String stockCode, @Param("transactionDate") LocalDate transactionDate);

    /** Profiles in force on a day carrying one of these ISINs (W-452): a fund found through the instrument registry. */
    @Query("SELECT i FROM ChargeInstrumentEntity i WHERE i.isin IN :isins"
            + " AND (i.status IS NULL OR i.status <> com.thiru.wealthlens.shared.dto.enums.EntityStatus.INACTIVE)"
            + " AND i.startDate <= :transactionDate"
            + " AND (i.endDate IS NULL OR i.endDate >= :transactionDate)")
    List<ChargeInstrumentEntity> findCandidatesByIsin(
            @Param("isins") Collection<String> isins, @Param("transactionDate") LocalDate transactionDate);

    Optional<ChargeInstrumentEntity> findByStockCodeAndStartDate(String stockCode, LocalDate startDate);

    List<ChargeInstrumentEntity> findByStockCode(String stockCode);

    /** A name or symbol change moves every row of the old code to the new one (W-356, D-1174). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ChargeInstrumentEntity r SET r.stockCode = :toStockCode WHERE r.stockCode = :stockCode")
    int renameStock(@Param("stockCode") String stockCode, @Param("toStockCode") String toStockCode);
}
