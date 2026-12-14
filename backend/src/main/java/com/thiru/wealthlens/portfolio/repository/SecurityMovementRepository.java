package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.entity.SecurityMovementEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SecurityMovementRepository extends JpaRepository<SecurityMovementEntity, String> {

    List<SecurityMovementEntity> findByEmail(String email);

    List<SecurityMovementEntity> findByEmailAndStockCode(String email, String stockCode);

    /** The user's live movements, the ones a replay reads; a voided one is left out. */
    List<SecurityMovementEntity> findByEmailAndVoidedFalse(String email);

    void deleteByEmail(String email);
}
