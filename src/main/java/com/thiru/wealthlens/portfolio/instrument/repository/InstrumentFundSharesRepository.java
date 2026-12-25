package com.thiru.wealthlens.portfolio.instrument.repository;

import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentFundSharesEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InstrumentFundSharesRepository extends JpaRepository<InstrumentFundSharesEntity, String> {

    Optional<InstrumentFundSharesEntity> findByStockCodeAndTaxYear(String stockCode, String taxYear);

    /** The newest year on file up to {@code taxYear}: a label's text order is its years' order. */
    Optional<InstrumentFundSharesEntity> findFirstByStockCodeAndTaxYearLessThanEqualOrderByTaxYearDesc(String stockCode, String taxYear);

    List<InstrumentFundSharesEntity> findByStockCode(String stockCode);

    List<InstrumentFundSharesEntity> findByStockCodeIn(Collection<String> stockCodes);
}
