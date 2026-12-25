package com.thiru.wealthlens.portfolio.event.repository;

import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CorporateActionLegRepository extends JpaRepository<CorporateActionLegEntity, String> {

    List<CorporateActionLegEntity> findByCorporateActionIdOrderByLegIndexAsc(String corporateActionId);

    List<CorporateActionLegEntity> findByCorporateActionIdInOrderByCorporateActionIdAscLegIndexAsc(
            Collection<String> corporateActionIds);

    List<CorporateActionLegEntity> findByTargetStockCode(String targetStockCode);

    void deleteByCorporateActionId(String corporateActionId);
}
