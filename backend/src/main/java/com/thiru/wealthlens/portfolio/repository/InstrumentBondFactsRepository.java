package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.entity.InstrumentBondFactsEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InstrumentBondFactsRepository extends JpaRepository<InstrumentBondFactsEntity, String> {

    Optional<InstrumentBondFactsEntity> findByStockCode(String stockCode);
}
