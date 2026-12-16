package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.entity.CustodyTransferEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CustodyTransferRepository extends JpaRepository<CustodyTransferEntity, String> {

    List<CustodyTransferEntity> findByEmail(String email);

    List<CustodyTransferEntity> findByEmailAndVoidedFalse(String email);

    void deleteByEmail(String email);
}
