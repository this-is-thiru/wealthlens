package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.entity.BrokerImportStartEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BrokerImportStartRepository extends JpaRepository<BrokerImportStartEntity, String> {

    Optional<BrokerImportStartEntity> findByEmailAndBrokerNameAndAccountHolderId(String email, BrokerName brokerName, String accountHolderId);

    void deleteByEmail(String email);

    /** Moves every row naming one holder to another, or renames it in place (W-502a, {@code AccountHolderMoved}). */
    @Modifying
    @Query("UPDATE BrokerImportStartEntity r SET r.accountHolderId = :toId, r.accountHolder = :name WHERE r.email = :email AND r.accountHolderId = :fromId")
    int moveHolder(@Param("email") String email, @Param("fromId") String fromId, @Param("toId") String toId, @Param("name") String name);

    List<BrokerImportStartEntity> findByEmailAndAccountHolderId(String email, String accountHolderId);
}
