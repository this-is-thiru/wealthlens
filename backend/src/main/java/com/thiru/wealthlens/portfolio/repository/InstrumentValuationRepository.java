package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.entity.InstrumentValuationEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InstrumentValuationRepository extends JpaRepository<InstrumentValuationEntity, String> {

    Optional<InstrumentValuationEntity> findByStockCodeAndValuedOn(String stockCode, LocalDate valuedOn);

    List<InstrumentValuationEntity> findByStockCodeInOrderByStockCodeAscValuedOnAsc(Set<String> stockCodes);
}
