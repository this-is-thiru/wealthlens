package com.thiru.wealthlens.portfolio.holding.repository;

import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface PortfolioRepository extends JpaRepository<AssetEntity, String>, JpaSpecificationExecutor<AssetEntity> {

    String OLDEST_FIRST = "ORDER BY a.auditMetadata.createdAt ASC NULLS FIRST, a.id ASC";

    /**
     * Every lot oldest first — creation time, the one lot stored before auditing first, then id — so each holding a view
     * combines shows its oldest lot's own fields and the list keeps one order (W-419, D-1002); with no order the
     * store's own would decide, which no column records.
     */
    @Query("SELECT a FROM AssetEntity a WHERE a.email = :email " + OLDEST_FIRST)
    List<AssetEntity> findByEmail(@Param("email") String email);

    /** Oldest first, as {@link #findByEmail}. */
    @Query("SELECT a FROM AssetEntity a WHERE a.email = :email AND a.accountHolderId = :holderId " + OLDEST_FIRST)
    List<AssetEntity> findByEmailAndAccountHolderId(@Param("email") String email, @Param("holderId") String holderId);

    /** One holder's lots with something left, oldest first. */
    @Query("SELECT a FROM AssetEntity a WHERE a.email = :email AND a.accountHolderId = :holderId AND a.quantity > 0 " + OLDEST_FIRST)
    List<AssetEntity> findHeld(@Param("email") String email, @Param("holderId") String holderId);

    /** One holding's lots, oldest first. */
    @Query("SELECT a FROM AssetEntity a WHERE a.email = :email AND a.stockCode = :stockCode AND a.brokerName = :brokerName"
            + " AND a.accountHolderId = :holderId " + OLDEST_FIRST)
    List<AssetEntity> findByHolding(@Param("email") String email, @Param("stockCode") String stockCode,
            @Param("brokerName") BrokerName brokerName, @Param("holderId") String holderId);

    /**
     * The lots a sale may take, FIFO: its stock, broker, holder and segment, bought on or before it — an intraday sale never takes
     * delivery shares, nor the other way round (W-385b). One date's lots in the order they were made, as {@link #OLDEST_FIRST} orders.
     * The holder is matched by its id, which every lot carries (W-502a).
     */
    @Query("SELECT a FROM AssetEntity a WHERE a.email = :email AND a.stockCode = :stockCode"
            + " AND a.brokerName = :brokerName AND a.segment = :segment"
            + " AND a.accountHolderId = :accountHolderId"
            + " AND COALESCE(a.availableFrom, a.transactionDate) <= :transactionDate"
            + " ORDER BY a.transactionDate ASC, a.auditMetadata.createdAt ASC NULLS FIRST, a.id ASC")
    List<AssetEntity> findEligibleHoldingsForSell(@Param("email") String email, @Param("stockCode") String stockCode,
            @Param("brokerName") BrokerName brokerName, @Param("accountHolderId") String accountHolderId,
            @Param("segment") TradeSegment segment, @Param("transactionDate") LocalDate transactionDate);

    List<AssetEntity> findByStockCode(String stockCode);

    /** Whether any lot carries this action's copy, whoever holds it (W-656); the copies are JSON, so the id is matched as written there. */
    @Query(nativeQuery = true, value = "SELECT EXISTS (SELECT 1 FROM portfolio.assets"
            + " WHERE corporate_actions_json LIKE '%\"id\":\"' || :corporateActionId || '\"%')")
    boolean existsCarryingCorporateAction(@Param("corporateActionId") String corporateActionId);

    /** One holder's lots at one broker with something left, oldest first. */
    @Query("SELECT a FROM AssetEntity a WHERE a.email = :email AND a.brokerName = :brokerName AND a.accountHolderId = :holderId"
            + " AND a.quantity > 0 " + OLDEST_FIRST)
    List<AssetEntity> findHeldAt(@Param("email") String email, @Param("brokerName") BrokerName brokerName, @Param("holderId") String holderId);

    List<AssetEntity> findByEmailAndStockCodeAndTransactionDateBefore(String email, String stockCode, LocalDate transactionDate);

    /**
     * A stock's lots by trade date, then oldest first as {@link #findByEmail}, so lots sharing a trade date — a bonus
     * allotted on two brokers, say — come back in one order (W-422, D-1011); by trade date alone they came back in
     * whatever order the store kept.
     */
    @Query("SELECT a FROM AssetEntity a WHERE a.email = :email AND a.stockCode = :stockCode ORDER BY a.transactionDate ASC, "
            + "a.auditMetadata.createdAt ASC NULLS FIRST, a.id ASC")
    List<AssetEntity> findByEmailAndStockCodeOrderByTransactionDate(@Param("email") String email, @Param("stockCode") String stockCode);

    /** Oldest first, as {@link #findByEmail}, scoped to the named stock codes (W-604 p3). */
    @Query("SELECT a FROM AssetEntity a WHERE a.email = :email AND a.stockCode IN :stockCodes " + OLDEST_FIRST)
    List<AssetEntity> findByEmailAndStockCodeIn(@Param("email") String email,
            @Param("stockCodes") Collection<String> stockCodes);

    /** Oldest first, as {@link #findByEmail}. */
    @Query("SELECT a FROM AssetEntity a WHERE a.email = :email AND a.assetType = :assetType " + OLDEST_FIRST)
    List<AssetEntity> findByEmailAndAssetType(@Param("email") String email, @Param("assetType") AssetType assetType);

    /** Oldest first, as {@link #findByEmail}; both dates included, as the derived query had them. */
    @Query("SELECT a FROM AssetEntity a WHERE a.email = :email AND a.transactionDate BETWEEN :startDate AND :endDate "
            + OLDEST_FIRST)
    List<AssetEntity> findByEmailAndTransactionDateBetween(@Param("email") String email, @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate);

    @Transactional
    void deleteByEmail(String email);

    long deleteByEmailAndAccountHolderIdAndBrokerName(String email, String accountHolderId, BrokerName brokerName);

    /** Moves every row naming a merged holder to the one it was merged into (W-502a, {@code AccountHolderMoved}). */
    @Modifying
    @Query("UPDATE AssetEntity r SET r.accountHolderId = :toId WHERE r.email = :email AND r.accountHolderId = :fromId")
    int moveHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId);

    /** Distinct stock codes across every user's lots, ever held (W-540q2). */
    @Query("SELECT DISTINCT a.stockCode FROM AssetEntity a WHERE a.stockCode IS NOT NULL")
    List<String> findDistinctStockCodes();

    /** Distinct ISINs across every user's lots, ever held (W-540q2). */
    @Query("SELECT DISTINCT a.isin FROM AssetEntity a WHERE a.isin IS NOT NULL")
    List<String> findDistinctIsins();
}
