package com.thiru.wealthlens.portfolio.trade.repository;

import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.TradeOutcomeYearRow;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public interface TradeOutcomeRepository extends JpaRepository<TradeOutcomeEntity, String>, JpaSpecificationExecutor<TradeOutcomeEntity> {

    @Query("SELECT DISTINCT t.sellDate FROM TradeOutcomeEntity t WHERE t.email = :email"
            + " AND t.accountHolderId = :holder AND t.stockCode = :stock")
    List<LocalDate> saleDatesForShare(@Param("email") String email, @Param("holder") String holder, @Param("stock") String stock);

    /** The brokers where this holder sold the share in a row that names no purchase or credit, as rows stored before V86 do not. */
    @Query("SELECT DISTINCT t.brokerName FROM TradeOutcomeEntity t WHERE t.email = :email"
            + " AND t.accountHolderId = :holder AND t.stockCode = :stock AND t.sourceBuyEntryId IS NULL")
    List<BrokerName> brokersOfSalesWithoutSource(@Param("email") String email, @Param("holder") String holder, @Param("stock") String stock);

    /** Only explicit declarations flow down live custody links. UNION also ends a repeated path. */
    @Query(nativeQuery = true, value = """
            WITH RECURSIVE evidence(entry_id, body, mode, prior_route, date_bound) AS (
                (SELECT id, share_evidence_json, NULL, NULL, NULL FROM portfolio.transactions
                 WHERE email = :email AND account_holder_id = :holder AND voided_at IS NULL AND share_evidence_json IS NOT NULL
                 UNION ALL
                 SELECT id, share_evidence_json,
                        CASE reason_code WHEN 'GIFT' THEN 'GIFT' WHEN 'FAMILY_TRANSFER' THEN 'GIFT'
                             WHEN 'ESOP_CREDIT' THEN 'ESOP' ELSE acquisition_mode END,
                        previous_owner_acquisition, acquisition_date_bound
                 FROM portfolio.security_movements
                 WHERE email = :email AND account_holder_id = :holder AND NOT voided AND share_evidence_json IS NOT NULL)
                UNION
                SELECT l.destination_lot_id, e.body, e.mode, e.prior_route, e.date_bound FROM evidence e
                JOIN portfolio.custody_transfer_lots l ON l.source_lot_id = e.entry_id
                JOIN portfolio.custody_transfers t ON t.id = l.transfer_id
                WHERE t.email = :email AND t.account_holder_id = :holder AND NOT t.voided
            )
            SELECT entry_id AS "entryId", body, mode, prior_route AS "priorRoute", date_bound AS "dateBound" FROM evidence
            """)
    List<RecordedEvidence> shareEvidence(@Param("email") String email, @Param("holder") String holder);

    /** The entries that hold what one account holder was given by another, where the holder is either of them, custody moves followed (W-968). */
    @Query(nativeQuery = true, value = """
            WITH RECURSIVE gifted(entry_id, gift_id, giver, receiver, relationship, given_on) AS (
                SELECT id, COALESCE(counterparty_movement_id, id), counterparty_holder_id, account_holder_id, receiver_relationship, movement_date
                FROM portfolio.security_movements
                WHERE email = :email AND direction = 'CREDIT' AND NOT voided AND reason_code IN ('GIFT', 'FAMILY_TRANSFER')
                  AND counterparty_holder_id <> account_holder_id AND :holder IN (counterparty_holder_id, account_holder_id)
                UNION
                SELECT l.destination_lot_id, g.gift_id, g.giver, g.receiver, g.relationship, g.given_on FROM gifted g
                JOIN portfolio.custody_transfer_lots l ON l.source_lot_id = g.entry_id
                JOIN portfolio.custody_transfers t ON t.id = l.transfer_id
                WHERE t.email = :email AND t.account_holder_id = g.receiver AND NOT t.voided
            )
            SELECT entry_id AS "entryId", gift_id AS "giftId", giver, receiver, relationship, given_on AS "givenOn" FROM gifted
            """)
    List<GiftedEntry> giftedEntries(@Param("email") String email, @Param("holder") String holder);

    /** An entry holding shares received as a gift from another account holder. */
    interface GiftedEntry {
        String getEntryId();

        String getGiftId();

        String getGiver();

        String getReceiver();

        String getRelationship();

        LocalDate getGivenOn();
    }

    List<TradeOutcomeEntity> findByEmailAndSourceBuyEntryIdInAndSellDateBetween(String email, Collection<String> sourceBuyEntryIds,
            LocalDate from, LocalDate to);

    /** The entry or destination lot that carries a declaration. */
    interface RecordedEvidence {
        String getEntryId();

        String getBody();

        String getMode();

        String getPriorRoute();

        String getDateBound();
    }

    List<TradeOutcomeEntity> findByEmail(String email);

    List<TradeOutcomeEntity> findByEmailAndAccountHolderId(String email, String accountHolderId);

    boolean existsByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndSellDateGreaterThanEqual(String email, String stockCode,
            BrokerName brokerName, String accountHolderId, LocalDate sellDate);

    /** Sales other than a property's, of the holder and between the days, both included, where given. The casts give an absent day its type. */
    @Query("SELECT t FROM TradeOutcomeEntity t WHERE t.email = :email AND (:holderId IS NULL OR t.accountHolderId = :holderId)"
            + " AND (CAST(:from AS LocalDate) IS NULL OR t.sellDate >= :from) AND (CAST(:to AS LocalDate) IS NULL OR t.sellDate <= :to)"
            + " AND (t.assetType IS NULL OR t.assetType <> com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType.LAND_OR_BUILDING)")
    List<TradeOutcomeEntity> findMarketSales(@Param("email") String email, @Param("holderId") String holderId,
            @Param("from") LocalDate from, @Param("to") LocalDate to);

    List<TradeOutcomeEntity> findByEmailAndStockCodeIn(String email, Collection<String> stockCodes);

    /** The rows one sale made, a row for each lot it took. */
    List<TradeOutcomeEntity> findByEmailAndSourceSellTransactionIdOrderById(String email, String sourceSellTransactionId);

    Optional<TradeOutcomeEntity> findByIdAndEmailAndAssetType(String id, String email, AssetType assetType);

    /** One holder's sales, a property's too, between the days, both included. */
    List<TradeOutcomeEntity> findByEmailAndAccountHolderIdAndSellDateBetween(String email, String accountHolderId, LocalDate from, LocalDate to);

    /**
     * One holder's non-property sale rows in a closed sell-date window, projected to the fields P&amp;L folding and
     * cost-evidence reporting read so no {@link TradeOutcomeEntity} enters the persistence context (W-604 p3, D-1480).
     */
    @Query("SELECT new com.thiru.wealthlens.portfolio.trade.dto.TradeOutcomeYearRow("
            + "t.id, t.stockCode, t.corporateActionAdjustedBuyPrice, t.buyQuantity, t.sellQuantity, t.sellPrice,"
            + " t.totalSellValue, t.netProfit, t.buyBrokerCharges, t.sellBrokerCharges, t.buyMiscCharges,"
            + " t.sellMiscCharges, t.sellDate, t.assetType, t.segment, t.costEvidence, t.stockName, t.brokerName, t.accountHolderId)"
            + " FROM TradeOutcomeEntity t"
            + " WHERE t.email = :email AND t.accountHolderId = :accountHolderId"
            + " AND t.sellDate >= :startsOn AND t.sellDate <= :endsOn"
            + " AND (t.assetType IS NULL OR t.assetType <> com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType.LAND_OR_BUILDING)")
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

    @Transactional
    void deleteByEmail(String email);

    List<TradeOutcomeEntity> findByEmailAndAccountHolderIdAndBrokerName(String email, String accountHolderId, BrokerName brokerName);

    long deleteByEmailAndAccountHolderIdAndBrokerName(String email, String accountHolderId, BrokerName brokerName);

    /** Moves every row naming a merged holder to the one it was merged into (W-502a, {@code AccountHolderMoved}). */
    @Modifying
    @Query("UPDATE TradeOutcomeEntity r SET r.accountHolderId = :toId WHERE r.email = :email AND r.accountHolderId = :fromId")
    int moveHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId);
}
