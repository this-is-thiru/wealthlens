package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.dto.TradeOutcomeYearRow;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public interface TradeOutcomeRepository extends JpaRepository<TradeOutcomeEntity, String> {

    List<TradeOutcomeEntity> findByEmail(String email);

    List<TradeOutcomeEntity> findByEmailAndStockCodeIn(String email, Collection<String> stockCodes);

    /** One user's rows of one asset type, a page at a time (property sales, W-225). */
    Page<TradeOutcomeEntity> findByEmailAndAssetType(String email, AssetType assetType, Pageable pageable);

    Optional<TradeOutcomeEntity> findByIdAndEmailAndAssetType(String id, String email, AssetType assetType);

    /**
     * One user's rows sold strictly between the two dates — both ends excluded, so a caller wanting a closed range
     * passes the days either side. Served by {@code trade_outcome_user_idx}.
     *
     * <p>Spring Data JPA's derived {@code Between} keyword maps to SQL's inclusive {@code BETWEEN}, while this
     * method excludes both ends — so this stays an explicit
     * JPQL query rather than a derived one (W-337e, D-949).
     */
    @Query("SELECT t FROM TradeOutcomeEntity t WHERE t.email = :email AND t.sellDate > :after AND t.sellDate < :before")
    List<TradeOutcomeEntity> findByEmailAndSellDateBetween(@Param("email") String email, @Param("after") LocalDate after,
            @Param("before") LocalDate before);

    /**
     * One holder's non-property sale rows in a closed sell-date window, projected to the fields P&amp;L folding and
     * cost-evidence reporting read so no {@link TradeOutcomeEntity} enters the persistence context (W-604 p3, D-1480).
     */
    @Query("SELECT new com.thiru.wealthlens.portfolio.dto.TradeOutcomeYearRow("
            + "t.id, t.stockCode, t.corporateActionAdjustedBuyPrice, t.buyQuantity, t.sellQuantity, t.sellPrice,"
            + " t.totalSellValue, t.netProfit, t.buyBrokerCharges, t.sellBrokerCharges, t.buyMiscCharges,"
            + " t.sellMiscCharges, t.sellDate, t.assetType, t.segment, t.costEvidence)"
            + " FROM TradeOutcomeEntity t"
            + " WHERE t.email = :email AND t.accountHolderId = :accountHolderId"
            + " AND t.sellDate >= :startsOn AND t.sellDate <= :endsOn"
            + " AND (t.assetType IS NULL OR t.assetType <> com.thiru.wealthlens.portfolio.dto.enums.AssetType.LAND_OR_BUILDING)")
    List<TradeOutcomeYearRow> findHolderYearRows(@Param("email") String email,
            @Param("accountHolderId") String accountHolderId, @Param("startsOn") LocalDate startsOn,
            @Param("endsOn") LocalDate endsOn);

    /**
     * Every realised row that consumed one of these buy lots, in one round trip.
     *
     * <p>The sell-side charges a lot has attracted are already allocated across lots here, so a
     * per-holding charge view reads them rather than re-deriving a split. Served by
     * {@code trade_outcome_buy_lot_idx}.
     */
    List<TradeOutcomeEntity> findByEmailAndSourceBuyLotIdIn(String email, Collection<String> sourceBuyLotIds);

    /** A name or symbol change moves every row of the old code to the new one (W-356, D-1174). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE TradeOutcomeEntity r SET r.stockCode = :toStockCode, r.stockName = :toStockName WHERE r.stockCode = :stockCode")
    int renameStock(@Param("stockCode") String stockCode, @Param("toStockCode") String toStockCode, @Param("toStockName") String toStockName);

    @Transactional
    void deleteByEmail(String email);

    List<TradeOutcomeEntity> findByEmailAndAccountHolderIdAndBrokerName(String email, String accountHolderId, BrokerName brokerName);

    long deleteByEmailAndAccountHolderIdAndBrokerName(String email, String accountHolderId, BrokerName brokerName);

    /** Moves every row naming a merged holder to the one it was merged into (W-502a, {@code AccountHolderMoved}). */
    @Modifying
    @Query("UPDATE TradeOutcomeEntity r SET r.accountHolderId = :toId WHERE r.email = :email AND r.accountHolderId = :fromId")
    int moveHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId);
}
