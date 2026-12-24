package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.entity.InstrumentAliasEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InstrumentAliasRepository extends JpaRepository<InstrumentAliasEntity, String> {

    /** Written out because a derived {@code BrokerName = null} never matches: an ISIN's row has no broker. */
    @Query("SELECT a FROM InstrumentAliasEntity a WHERE a.kind = :kind AND a.value = :value"
            + " AND ((:brokerName IS NULL AND a.brokerName IS NULL) OR a.brokerName = :brokerName)")
    Optional<InstrumentAliasEntity> findAlias(@Param("kind") InstrumentAliasKind kind, @Param("brokerName") BrokerName brokerName,
            @Param("value") String value);

    List<InstrumentAliasEntity> findByKind(InstrumentAliasKind kind);

    List<InstrumentAliasEntity> findByKindAndStockCode(InstrumentAliasKind kind, String stockCode);

    List<InstrumentAliasEntity> findByStockCodeIn(Collection<String> stockCodes);

    /** Every alias carrying a value, across brokers and kinds (W-540q2). */
    List<InstrumentAliasEntity> findByValue(String value);

    /** A name or symbol change moves every row of the old code to the new one (W-356, D-1174). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE InstrumentAliasEntity r SET r.stockCode = :toStockCode WHERE r.stockCode = :stockCode")
    int renameStock(@Param("stockCode") String stockCode, @Param("toStockCode") String toStockCode);
}
