package com.thiru.wealthlens.portfolio.event.repository;

import com.thiru.wealthlens.portfolio.event.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppliedCorporateActionRepository extends JpaRepository<AppliedCorporateActionEntity, String> {

    boolean existsByCorporateActionId(String corporateActionId);

    boolean existsByCorporateActionIdAndEmailAndBrokerName(String corporateActionId, String email, BrokerName brokerName);

    boolean existsByCorporateActionIdAndEmailAndBrokerNameAndAccountHolderId(
            String corporateActionId, String email, BrokerName brokerName, String accountHolderId);

    List<AppliedCorporateActionEntity> findByStockCode(String stockCode);

    List<AppliedCorporateActionEntity> findByEmail(String email);

    List<AppliedCorporateActionEntity> findByEmailAndAccountHolderId(String email, String accountHolderId);

    void deleteByEmail(String email);

    List<AppliedCorporateActionEntity> findByEmailAndAccountHolderIdAndBrokerName(
            String email, String accountHolderId, BrokerName brokerName);

    long deleteByEmailAndAccountHolderIdAndBrokerName(String email, String accountHolderId, BrokerName brokerName);
}
