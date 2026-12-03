package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.entity.InstrumentFundSharesEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InstrumentFundSharesRepository extends JpaRepository<InstrumentFundSharesEntity, String> {

    Optional<InstrumentFundSharesEntity> findByStockCodeAndTaxYear(String stockCode, String taxYear);

    List<InstrumentFundSharesEntity> findByStockCode(String stockCode);

    /** A name or symbol change moves every row of the old code to the new one (W-356, D-1174). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE InstrumentFundSharesEntity r SET r.stockCode = :toStockCode WHERE r.stockCode = :stockCode")
    int renameStock(@Param("stockCode") String stockCode, @Param("toStockCode") String toStockCode);
}
