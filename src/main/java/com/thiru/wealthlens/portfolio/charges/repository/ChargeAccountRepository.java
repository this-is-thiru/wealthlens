package com.thiru.wealthlens.portfolio.charges.repository;

import com.thiru.wealthlens.portfolio.charges.dto.enums.AmcChargeFrequency;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeAccountEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface ChargeAccountRepository extends JpaRepository<ChargeAccountEntity, String> {

    Optional<ChargeAccountEntity> findByEmailAndBrokerNameAndDematAccountId(
            String email, BrokerName brokerName, String dematAccountId);

    List<ChargeAccountEntity> findByEmail(String email);

    @Query("SELECT a FROM ChargeAccountEntity a WHERE a.amcFrequency = :frequency"
            + " AND a.status = com.thiru.wealthlens.shared.dto.enums.EntityStatus.ACTIVE"
            + " AND (a.lastBilledThrough IS NULL OR a.lastBilledThrough < :billedThroughBefore)")
    List<ChargeAccountEntity> findDueForAmc(
            @Param("frequency") AmcChargeFrequency frequency,
            @Param("billedThroughBefore") LocalDate billedThroughBefore);

    /** The accounts {@link #findDueForAmc} reads, held until the caller's transaction ends: a second run waits, then finds them billed (W-308). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM ChargeAccountEntity a WHERE a.amcFrequency = :frequency"
            + " AND a.status = com.thiru.wealthlens.shared.dto.enums.EntityStatus.ACTIVE"
            + " AND (a.lastBilledThrough IS NULL OR a.lastBilledThrough < :billedThroughBefore)"
            + " ORDER BY a.id")
    List<ChargeAccountEntity> findDueForAmcLocked(
            @Param("frequency") AmcChargeFrequency frequency,
            @Param("billedThroughBefore") LocalDate billedThroughBefore);

    @Transactional
    void deleteByEmail(String email);

    /** Moves every row naming a merged holder to the one it was merged into (W-502a, {@code AccountHolderMoved}). */
    @Modifying
    @Query("UPDATE ChargeAccountEntity r SET r.accountHolderId = :toId WHERE r.email = :email AND r.accountHolderId = :fromId")
    int moveHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId);
}
