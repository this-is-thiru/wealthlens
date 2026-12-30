package com.thiru.wealthlens.portfolio.holding.repository;

import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CustodyTransferRepository extends JpaRepository<CustodyTransferEntity, String>, JpaSpecificationExecutor<CustodyTransferEntity> {

    List<CustodyTransferEntity> findByEmail(String email);

    /** Newest first, narrowed by each fact given. */
    @Query("SELECT t FROM CustodyTransferEntity t WHERE t.email = :email AND (:includeVoided = true OR t.voided = false)"
            + " AND (:holderId IS NULL OR t.accountHolderId = :holderId) AND (:stockCode IS NULL OR t.stockCode = :stockCode)"
            + " ORDER BY t.transferDate DESC, t.id DESC")
    List<CustodyTransferEntity> findNarrowed(@Param("email") String email, @Param("holderId") String holderId,
            @Param("stockCode") String stockCode, @Param("includeVoided") boolean includeVoided);

    List<CustodyTransferEntity> findByEmailAndVoidedFalse(String email);

    List<CustodyTransferEntity> findByEmailAndStockCodeInAndVoidedFalse(String email, Collection<String> stockCodes);

    @Query("SELECT t FROM CustodyTransferEntity t WHERE t.email = :email AND t.accountHolderId = :accountHolderId"
            + " AND (t.fromBroker = :brokerName OR t.toBroker = :brokerName) AND t.voided = false"
            + " ORDER BY t.transferDate ASC, t.id ASC")
    List<CustodyTransferEntity> findLiveTouchingBroker(@Param("email") String email,
            @Param("accountHolderId") String accountHolderId, @Param("brokerName") BrokerName brokerName);

    /** Moves every custody transfer naming a merged holder to the holder it was merged into (W-574). */
    @Modifying
    @Query("UPDATE CustodyTransferEntity t SET t.accountHolderId = :toId"
            + " WHERE t.email = :email AND t.accountHolderId = :fromId")
    int moveHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId);

    void deleteByEmail(String email);
}
