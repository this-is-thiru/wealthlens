package com.thiru.wealthlens.portfolio.event.repository;

import com.thiru.wealthlens.portfolio.event.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AppliedCorporateActionRepository extends JpaRepository<AppliedCorporateActionEntity, String> {

    boolean existsByCorporateActionId(String corporateActionId);

    /** The ids of those of {@code actions} already applied for this user and broker, in one query however many there are (W-695). */
    default Set<String> appliedAmong(Collection<CorporateActionEntity> actions, String email, BrokerName brokerName) {
        return actions.isEmpty() ? Set.of()
                : appliedIds(actions.stream().map(CorporateActionEntity::getId).toList(), email, brokerName);
    }

    @Query("SELECT DISTINCT a.corporateActionId FROM AppliedCorporateActionEntity a"
            + " WHERE a.corporateActionId IN :actionIds AND a.email = :email AND a.brokerName = :brokerName")
    Set<String> appliedIds(@Param("actionIds") Collection<String> actionIds, @Param("email") String email,
            @Param("brokerName") BrokerName brokerName);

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
