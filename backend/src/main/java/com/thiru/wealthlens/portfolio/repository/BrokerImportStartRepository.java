package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.entity.BrokerImportStartEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BrokerImportStartRepository extends JpaRepository<BrokerImportStartEntity, String> {

    Optional<BrokerImportStartEntity> findByEmailAndBrokerNameAndAccountHolder(String email, BrokerName brokerName, String accountHolder);

    void deleteByEmail(String email);
}
