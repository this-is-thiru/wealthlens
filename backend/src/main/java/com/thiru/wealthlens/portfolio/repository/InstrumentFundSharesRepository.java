package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.entity.InstrumentFundSharesEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InstrumentFundSharesRepository extends JpaRepository<InstrumentFundSharesEntity, String> {

    Optional<InstrumentFundSharesEntity> findByStockCodeAndTaxYear(String stockCode, String taxYear);
}
