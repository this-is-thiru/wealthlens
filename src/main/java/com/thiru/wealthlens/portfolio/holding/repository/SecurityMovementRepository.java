package com.thiru.wealthlens.portfolio.holding.repository;

import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SecurityMovementRepository extends JpaRepository<SecurityMovementEntity, String>, JpaSpecificationExecutor<SecurityMovementEntity> {

    List<SecurityMovementEntity> findByEmail(String email);

    /** Newest first, voided ones included, narrowed by each fact given. */
    @Query("SELECT m FROM SecurityMovementEntity m WHERE m.email = :email AND (:holderId IS NULL OR m.accountHolderId = :holderId)"
            + " AND (:brokerName IS NULL OR m.brokerName = :brokerName) AND (:stockCode IS NULL OR m.stockCode = :stockCode)"
            + " AND (:reasonCode IS NULL OR m.reasonCode = :reasonCode) ORDER BY m.movementDate DESC, m.id DESC")
    List<SecurityMovementEntity> findNarrowed(@Param("email") String email, @Param("holderId") String holderId,
            @Param("brokerName") BrokerName brokerName, @Param("stockCode") String stockCode, @Param("reasonCode") MovementReasonCode reasonCode);

    List<SecurityMovementEntity> findByEmailAndStockCodeIn(String email, Collection<String> stockCodes);

    List<SecurityMovementEntity> findByEmailAndStockCode(String email, String stockCode);

    /** What a holder gave away between the days, both included, a voided gift left out. */
    @Query("SELECT m FROM SecurityMovementEntity m WHERE m.email = :email AND m.accountHolderId = :holderId AND m.voided = false"
            + " AND m.direction = com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection.DEBIT"
            + " AND m.reasonCode IN (com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode.GIFT,"
            + " com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode.FAMILY_TRANSFER)"
            + " AND m.movementDate BETWEEN :from AND :to")
    List<SecurityMovementEntity> findGiftsMade(@Param("email") String email, @Param("holderId") String holderId,
            @Param("from") LocalDate from, @Param("to") LocalDate to);

    /** The live credits these gifts made. */
    List<SecurityMovementEntity> findByEmailAndCounterpartyMovementIdInAndDirectionAndVoidedFalse(String email, Collection<String> giftIds,
            MovementDirection direction);

    List<SecurityMovementEntity> findByEmailAndIdInAndVoidedFalse(String email, Collection<String> ids);

    /** One holder's live credits of one stock and reason, whoever entered them (W-540l2). */
    List<SecurityMovementEntity> findByEmailAndAccountHolderIdAndStockCodeAndReasonCodeAndVoidedFalse(
            String email, String accountHolderId, String stockCode, MovementReasonCode reasonCode);

    /** Distinct stock codes across every user's movements, ever credited (W-540q2). */
    @Query("SELECT DISTINCT m.stockCode FROM SecurityMovementEntity m WHERE m.stockCode IS NOT NULL")
    List<String> findDistinctStockCodes();

    /** Distinct ISINs across every user's movements, ever credited (W-540q2). */
    @Query("SELECT DISTINCT m.isin FROM SecurityMovementEntity m WHERE m.isin IS NOT NULL")
    List<String> findDistinctIsins();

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
