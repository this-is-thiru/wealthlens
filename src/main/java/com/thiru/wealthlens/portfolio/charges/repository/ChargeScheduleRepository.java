package com.thiru.wealthlens.portfolio.charges.repository;

import com.thiru.wealthlens.portfolio.charges.entity.ChargeScheduleEntity;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChargeScheduleRepository extends JpaRepository<ChargeScheduleEntity, String> {

    /** Every card of a broker that may price a trade, closed ones too: a backdated trade is priced by the card of its day (ADR-12). */
    @Query("SELECT s FROM ChargeScheduleEntity s WHERE s.brokerName = :brokerName"
            + " AND (s.status IS NULL OR s.status <> com.thiru.wealthlens.shared.dto.enums.EntityStatus.INACTIVE)")
    List<ChargeScheduleEntity> findUsableByBroker(@Param("brokerName") BrokerName brokerName);

    /** The same for the cards naming no broker, the statutory charges (D-380). */
    @Query("SELECT s FROM ChargeScheduleEntity s WHERE s.brokerName IS NULL"
            + " AND (s.status IS NULL OR s.status <> com.thiru.wealthlens.shared.dto.enums.EntityStatus.INACTIVE)")
    List<ChargeScheduleEntity> findUsableStatutory();

    Optional<ChargeScheduleEntity> findByScheduleCode(String scheduleCode);

    @Query("SELECT s FROM ChargeScheduleEntity s"
            + " WHERE ((:brokerName IS NULL AND s.brokerName IS NULL) OR s.brokerName = :brokerName)"
            + " AND ((:assetType IS NULL AND s.assetType IS NULL) OR CAST(s.assetType AS string) = :assetType)"
            + " AND ((:segment IS NULL AND s.segment IS NULL) OR CAST(s.segment AS string) = :segment)"
            + " AND ((:exchange IS NULL AND s.exchange IS NULL) OR s.exchange = :exchange)"
            + " AND ((:planCode IS NULL AND s.planCode IS NULL) OR s.planCode = :planCode)"
            + " AND ((:instrumentKind IS NULL AND s.instrumentKind IS NULL) OR CAST(s.instrumentKind AS string) = :instrumentKind)"
            + " AND (s.status IS NULL OR s.status <> com.thiru.wealthlens.shared.dto.enums.EntityStatus.INACTIVE)"
            + " AND s.endDate IS NULL")
    Optional<ChargeScheduleEntity> findOpenScheduleForScope(
            @Param("brokerName") BrokerName brokerName, @Param("assetType") String assetType,
            @Param("segment") String segment, @Param("exchange") String exchange,
            @Param("planCode") String planCode, @Param("instrumentKind") String instrumentKind);

    /** Newest card first; cards sharing a start date by code, so the order is the same on any store (W-411). */
    List<ChargeScheduleEntity> findByBrokerNameOrderByStartDateDescScheduleCodeAsc(BrokerName brokerName);

    List<ChargeScheduleEntity> findByVerifiedOnIsNullOrVerifiedOnBefore(LocalDate horizon);
}
