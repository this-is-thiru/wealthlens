package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.entity.InstrumentBusinessTrustEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InstrumentBusinessTrustRepository extends JpaRepository<InstrumentBusinessTrustEntity, String> {

    Optional<InstrumentBusinessTrustEntity> findByStockCode(String stockCode);
}
