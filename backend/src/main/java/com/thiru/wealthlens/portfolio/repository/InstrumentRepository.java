package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.entity.InstrumentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** Instruments by stock code, which is their id. */
public interface InstrumentRepository extends JpaRepository<InstrumentEntity, String> {
}
