package com.thiru.wealthlens.portfolio.instrument.repository;

import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentValuationEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InstrumentValuationRepository extends JpaRepository<InstrumentValuationEntity, String> {

    /** Written out because a derived {@code exchange = null} never matches: a hand-entered row has no exchange. */
    @Query("SELECT v FROM InstrumentValuationEntity v WHERE v.stockCode = :stockCode AND v.valuedOn = :valuedOn"
            + " AND ((:exchange IS NULL AND v.exchange IS NULL) OR v.exchange = :exchange)")
    Optional<InstrumentValuationEntity> findObservation(@Param("stockCode") String stockCode,
            @Param("valuedOn") LocalDate valuedOn, @Param("exchange") String exchange);

    List<InstrumentValuationEntity> findByStockCodeInOrderByStockCodeAscValuedOnAsc(Set<String> stockCodes);

    List<InstrumentValuationEntity> findByStockCode(String stockCode);

    List<InstrumentValuationEntity> findByValuedOnAndExchangeIsNull(LocalDate valuedOn);
}
