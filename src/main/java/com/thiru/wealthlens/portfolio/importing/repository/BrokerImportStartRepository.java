package com.thiru.wealthlens.portfolio.importing.repository;

import com.thiru.wealthlens.portfolio.importing.entity.BrokerImportStartEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BrokerImportStartRepository extends JpaRepository<BrokerImportStartEntity, String> {

    @Modifying
    @Query(value = """
            LOCK TABLE portfolio.transactions, portfolio.security_movements, portfolio.custody_transfers
            IN SHARE ROW EXCLUSIVE MODE
            """, nativeQuery = true)
    void lockHandEntryTables();

    @Query(value = """
            SELECT kind, id, entry_date AS "entryDate" FROM (
                SELECT 'trade' AS kind, id, transaction_date AS entry_date
                FROM portfolio.transactions
                WHERE email = :email AND broker_name = :broker AND account_holder_id = :holder
                    AND transaction_date < :start AND voided_at IS NULL
                    AND (idempotency_key IS NULL OR NOT starts_with(idempotency_key, :importPrefix))
                UNION ALL
                SELECT 'movement', id, movement_date
                FROM portfolio.security_movements
                WHERE email = :email AND broker_name = :broker AND account_holder_id = :holder
                    AND movement_date < :start AND NOT voided AND reason_code <> 'OPENING_POSITION'
                UNION ALL
                SELECT 'custody transfer', id, transfer_date
                FROM portfolio.custody_transfers
                WHERE email = :email AND to_broker = :broker AND account_holder_id = :holder
                    AND transfer_date < :start AND NOT voided
            ) entries ORDER BY entry_date, id, kind LIMIT 1
            """, nativeQuery = true)
    Optional<HandEntry> earliestHandEntry(@Param("email") String email, @Param("broker") String broker,
            @Param("holder") String holder, @Param("start") LocalDate start, @Param("importPrefix") String importPrefix);

    @Modifying
    @Query("UPDATE BrokerImportStartEntity r SET r.startsOn = :date WHERE r.email = :email AND r.brokerName = :broker"
            + " AND r.accountHolderId = :holder AND r.startsOn > :date")
    int moveEarlier(@Param("email") String email, @Param("broker") BrokerName broker,
            @Param("holder") String holder, @Param("date") LocalDate date);

    Optional<BrokerImportStartEntity> findByEmailAndBrokerNameAndAccountHolderId(String email, BrokerName brokerName, String accountHolderId);

    List<BrokerImportStartEntity> findByEmailOrderByBrokerNameAscAccountHolderIdAsc(String email);

    void deleteByEmail(String email);

    long deleteByEmailAndAccountHolderIdAndBrokerName(String email, String accountHolderId, BrokerName brokerName);

    /** Moves every row naming a merged holder to the one it was merged into (W-502a, {@code AccountHolderMoved}). */
    @Modifying
    @Query("UPDATE BrokerImportStartEntity r SET r.accountHolderId = :toId WHERE r.email = :email AND r.accountHolderId = :fromId")
    int moveHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId);

    List<BrokerImportStartEntity> findByEmailAndAccountHolderId(String email, String accountHolderId);

    interface HandEntry {
        String getKind();

        String getId();

        LocalDate getEntryDate();
    }
}
