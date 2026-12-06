package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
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

    /** Moves every row naming a merged holder to the one it was merged into (W-502a, {@code AccountHolderMoved}). */
    @Modifying
    @Query("UPDATE TradeOutcomeEntity r SET r.accountHolderId = :toId WHERE r.email = :email AND r.accountHolderId = :fromId")
    int moveHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId);

    /**
     * Moves the trade outcomes entered as OUTSOURCED from one holder to another (W-505a, D-1276 C1a). The type is no field since
     * W-505b (C4a), so this reads the column; both go with W-507.
     */
    @Modifying
    @Query(value = "UPDATE portfolio.trade_outcomes SET account_holder_id = :toId WHERE email = :email AND account_holder_id = :fromId"
            + " AND account_type = 'OUTSOURCED'", nativeQuery = true)
    int moveOutsourcedHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId);
}
