package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.entity.InstrumentBondFactsEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InstrumentBondFactsRepository extends JpaRepository<InstrumentBondFactsEntity, String> {

    Optional<InstrumentBondFactsEntity> findByStockCode(String stockCode);

    /** A name or symbol change moves every row of the old code to the new one (W-356, D-1174). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE InstrumentBondFactsEntity r SET r.stockCode = :toStockCode WHERE r.stockCode = :stockCode")
    int renameStock(@Param("stockCode") String stockCode, @Param("toStockCode") String toStockCode);
}
