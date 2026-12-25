package com.thiru.wealthlens.brokercharges.repository;

import com.thiru.wealthlens.brokercharges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.brokercharges.dto.enums.ChargeResolution;
import com.thiru.wealthlens.brokercharges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface UserChargeRepository extends JpaRepository<UserChargeEntity, String>, JpaSpecificationExecutor<UserChargeEntity> {

    @Query("SELECT COUNT(u) > 0 FROM UserChargeEntity u JOIN u.amountByCode a"
            + " WHERE u.email = :email"
            + " AND u.accountHolderId = :accountHolderId"
            + " AND u.brokerName = :brokerName AND u.stockCode = :stockCode"
            + " AND u.transactionDate = :transactionDate"
            + " AND KEY(a) = :chargeCode AND VALUE(a) > 0")
    boolean existsChargeForScripOnDate(
            @Param("email") String email, @Param("accountHolderId") String accountHolderId,
            @Param("brokerName") BrokerName brokerName, @Param("stockCode") String stockCode,
            @Param("transactionDate") LocalDate transactionDate, @Param("chargeCode") String chargeCode);

    @Query("SELECT COUNT(u) > 0 FROM UserChargeEntity u JOIN u.amountByCode a"
            + " WHERE u.email = :email"
            + " AND u.accountHolderId = :accountHolderId"
            + " AND u.orderId = :orderId"
            + " AND KEY(a) = :chargeCode AND VALUE(a) > 0")
    boolean existsChargeForOrder(
            @Param("email") String email, @Param("accountHolderId") String accountHolderId,
            @Param("orderId") String orderId, @Param("chargeCode") String chargeCode);

    @Query("SELECT COUNT(u) > 0 FROM UserChargeEntity u JOIN u.amountByCode a"
            + " WHERE u.email = :email"
            + " AND u.accountHolderId = :accountHolderId"
            + " AND u.brokerName = :brokerName AND u.transactionDate = :transactionDate"
            + " AND KEY(a) = :chargeCode AND VALUE(a) > 0")
    boolean existsChargeForDay(
            @Param("email") String email, @Param("accountHolderId") String accountHolderId,
            @Param("brokerName") BrokerName brokerName, @Param("transactionDate") LocalDate transactionDate,
            @Param("chargeCode") String chargeCode);

    Optional<UserChargeEntity> findByEmailAndTransactionId(String email, String transactionId);

    List<UserChargeEntity> findByEmailAndTransactionIdIn(String email, Collection<String> transactionIds);

    /** Newest trade first, the id breaking a tie as the paged history does (D-861 C3a), so any store answers alike (W-412). */
    List<UserChargeEntity> findByEmailOrderByTransactionDateDescIdAsc(String email);

    Page<UserChargeEntity> findByEmail(String email, Pageable pageable);

    Page<UserChargeEntity> findByEmailAndAssetType(String email, AssetType assetType, Pageable pageable);

    Page<UserChargeEntity> findByEmailAndTransactionDateBetween(String email, LocalDate from, LocalDate to, Pageable pageable);

    Page<UserChargeEntity> findByEmailAndTransactionDateBetweenAndAssetType(
            String email, LocalDate from, LocalDate to, AssetType assetType, Pageable pageable);

    /** In the same order as {@link #findByEmailOrderByTransactionDateDescIdAsc} (W-412). */
    List<UserChargeEntity> findByEmailAndResolutionInOrderByTransactionDateDescIdAsc(String email, List<ChargeResolution> resolutions);

    /** Every user's rows of one resolution, oldest first (W-666). */
    List<UserChargeEntity> findByResolutionOrderByTransactionDateAscIdAsc(ChargeResolution resolution);

    @Transactional
    void deleteByEmail(String email);

    /** Drops the charges of one voided intraday trade, so no later fold of its year counts them (W-624). */
    void deleteByEmailAndTransactionId(String email, String transactionId);

    List<UserChargeEntity> findByEmailAndAccountHolderIdAndBrokerNameAndEventIn(
            String email, String accountHolderId, BrokerName brokerName, Collection<ChargeEvent> events);

    long deleteByEmailAndAccountHolderIdAndBrokerNameAndEventIn(
            String email, String accountHolderId, BrokerName brokerName, Collection<ChargeEvent> events);

    List<UserChargeEntity> findByEmailAndAccountHolderIdAndEventInAndTransactionDateBetween(
            String email, String accountHolderId, Collection<ChargeEvent> events, LocalDate from, LocalDate to);

    /** Whether the holder has a charge that a scheme's own rules, such as an exit load, took part in (W-625). */
    boolean existsByEmailAndAccountHolderIdAndInstrumentIdIsNotNull(String email, String accountHolderId);

    /** A name or symbol change moves every row of the old code to the new one (W-356, D-1174). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE UserChargeEntity r SET r.stockCode = :toStockCode WHERE r.stockCode = :stockCode")
    int renameStock(@Param("stockCode") String stockCode, @Param("toStockCode") String toStockCode);

    /** Moves every row naming a merged holder to the one it was merged into (W-502a, {@code AccountHolderMoved}). */
    @Modifying
    @Query("UPDATE UserChargeEntity r SET r.accountHolderId = :toId WHERE r.email = :email AND r.accountHolderId = :fromId")
    int moveHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId);
}
