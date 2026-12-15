package com.thiru.wealthlens.corporate.repository;

import com.thiru.wealthlens.corporate.dto.enums.StagedCorporateActionStatus;
import com.thiru.wealthlens.corporate.entity.StagedCorporateActionEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StagedCorporateActionRepository extends JpaRepository<StagedCorporateActionEntity, String> {

    Page<StagedCorporateActionEntity> findByStatus(StagedCorporateActionStatus status, Pageable pageable);
}
