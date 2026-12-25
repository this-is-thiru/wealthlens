package com.thiru.wealthlens.portfolio.holding.repository;

import com.thiru.wealthlens.portfolio.holding.entity.CoveredPeriodEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CoveredPeriodRepository extends JpaRepository<CoveredPeriodEntity, String> {

    List<CoveredPeriodEntity> findByEmail(String email);

    List<CoveredPeriodEntity> findByEmailAndBrokerNameAndAccountHolderId(String email, BrokerName brokerName, String accountHolderId);

    @Modifying
    @Query("DELETE FROM CoveredPeriodEntity r WHERE r.email = :email")
    void deleteByEmail(@Param("email") String email);

    long deleteByEmailAndAccountHolderIdAndBrokerName(String email, String accountHolderId, BrokerName brokerName);

    @Modifying
    @Query("UPDATE CoveredPeriodEntity r SET r.accountHolderId = :toId WHERE r.email = :email AND r.accountHolderId = :fromId")
    void moveHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId);
}
