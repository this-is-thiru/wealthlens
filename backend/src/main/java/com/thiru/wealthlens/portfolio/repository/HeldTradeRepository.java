package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.dto.enums.HeldTradeStatus;
import com.thiru.wealthlens.portfolio.entity.HeldTradeEntity;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HeldTradeRepository extends JpaRepository<HeldTradeEntity, String> {

    long countByEmailAndStatusIn(String email, Collection<HeldTradeStatus> statuses);

    boolean existsByEmailAndStockCodeAndBrokerNameAndAccountHolderAndStatusIn(String email, String stockCode, BrokerName brokerName,
            String accountHolder, Collection<HeldTradeStatus> statuses);

    boolean existsByEmailAndStockCodeAndBrokerNameAndStatusIn(String email, String stockCode, BrokerName brokerName,
            Collection<HeldTradeStatus> statuses);

    boolean existsByEmailAndIdempotencyKey(String email, String idempotencyKey);

    Optional<HeldTradeEntity> findByIdAndEmail(String id, String email);

    List<HeldTradeEntity> findByEmailAndStockCodeAndBrokerNameAndAccountHolderAndStatusOrderByExecutedAtAscFileRowAsc(String email,
            String stockCode, BrokerName brokerName, String accountHolder, HeldTradeStatus status);

    Page<HeldTradeEntity> findByEmailAndStatusIn(String email, Collection<HeldTradeStatus> statuses, Pageable pageable);

    List<HeldTradeEntity> findByStockCodeAndTransactionDateBefore(String stockCode, LocalDate transactionDate);

    void deleteByEmail(String email);
}
