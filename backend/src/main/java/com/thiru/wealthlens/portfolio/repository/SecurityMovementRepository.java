package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.entity.SecurityMovementEntity;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SecurityMovementRepository extends JpaRepository<SecurityMovementEntity, String> {

    List<SecurityMovementEntity> findByEmail(String email);

    List<SecurityMovementEntity> findByEmailAndStockCodeIn(String email, Collection<String> stockCodes);

    List<SecurityMovementEntity> findByEmailAndStockCode(String email, String stockCode);

    /** The user's live movements, the ones a replay reads; a voided one is left out. */
    List<SecurityMovementEntity> findByEmailAndVoidedFalse(String email);

    /** One holder's live credits of one stock and reason, whoever entered them (W-540l2). */
    List<SecurityMovementEntity> findByEmailAndAccountHolderIdAndStockCodeAndReasonCodeAndVoidedFalse(
            String email, String accountHolderId, String stockCode, MovementReasonCode reasonCode);

    /** Distinct stock codes across every user's movements, ever credited (W-540q2). */
    @Query("SELECT DISTINCT m.stockCode FROM SecurityMovementEntity m WHERE m.stockCode IS NOT NULL")
    List<String> findDistinctStockCodes();

    /** Distinct ISINs across every user's movements, ever credited (W-540q2). */
    @Query("SELECT DISTINCT m.isin FROM SecurityMovementEntity m WHERE m.isin IS NOT NULL")
    List<String> findDistinctIsins();

    /** Moves every movement naming an old code to the code that absorbed it (W-574). */
    @Modifying
    @Query("UPDATE SecurityMovementEntity m SET m.stockCode = :toStockCode, m.stockName = :toStockName"
            + " WHERE m.stockCode = :stockCode")
    int renameStock(@Param("stockCode") String stockCode, @Param("toStockCode") String toStockCode,
            @Param("toStockName") String toStockName);

    /** Moves every movement naming a merged holder to the holder it was merged into (W-574). */
    @Modifying
    @Query("UPDATE SecurityMovementEntity m SET m.accountHolderId = :toId"
            + " WHERE m.email = :email AND m.accountHolderId = :fromId")
    int moveHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId);

    /** Moves every movement naming a merged holder as its counterparty to the holder it was merged into (W-574). */
    @Modifying
    @Query("UPDATE SecurityMovementEntity m SET m.counterpartyHolderId = :toId"
            + " WHERE m.email = :email AND m.counterpartyHolderId = :fromId")
    int moveCounterpartyHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId);

    void deleteByEmail(String email);

    long deleteByEmailAndAccountHolderIdAndBrokerName(String email, String accountHolderId, BrokerName brokerName);
}
