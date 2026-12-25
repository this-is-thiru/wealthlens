package com.thiru.wealthlens.portfolio.trade.repository;

import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.HeldTradeStatus;
import com.thiru.wealthlens.portfolio.trade.entity.HeldTradeEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface HeldTradeRepository extends JpaRepository<HeldTradeEntity, String> {

    long countByEmailAndStatusIn(String email, Collection<HeldTradeStatus> statuses);

    boolean existsByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndStatusIn(String email, String stockCode, BrokerName brokerName,
            String accountHolderId, Collection<HeldTradeStatus> statuses);

    boolean existsByEmailAndStockCodeAndBrokerNameAndStatusIn(String email, String stockCode, BrokerName brokerName,
            Collection<HeldTradeStatus> statuses);

    boolean existsByEmailAndIdempotencyKey(String email, String idempotencyKey);

    Optional<HeldTradeEntity> findByIdAndEmail(String id, String email);

    List<HeldTradeEntity> findByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndStatusOrderByExecutedAtAscFileRowAsc(String email,
            String stockCode, BrokerName brokerName, String accountHolderId, HeldTradeStatus status);

    Page<HeldTradeEntity> findByEmailAndStatusIn(String email, Collection<HeldTradeStatus> statuses, Pageable pageable);

    List<HeldTradeEntity> findByStockCode(String stockCode);

    void deleteByEmail(String email);

    long deleteByEmailAndAccountHolderIdAndBrokerName(String email, String accountHolderId, BrokerName brokerName);

    /** Moves every row naming a merged holder to the one it was merged into (W-502a, {@code AccountHolderMoved}). */
    @Modifying
    @Query("UPDATE HeldTradeEntity r SET r.accountHolderId = :toId WHERE r.email = :email AND r.accountHolderId = :fromId")
    int moveHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId);
}
