package com.thiru.wealthlens.portfolio.repository;

import com.thiru.wealthlens.portfolio.entity.SecurityMovementEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SecurityMovementRepository extends JpaRepository<SecurityMovementEntity, String> {

    List<SecurityMovementEntity> findByEmail(String email);

    List<SecurityMovementEntity> findByEmailAndStockCode(String email, String stockCode);

    /** The user's live movements, the ones a replay reads; a voided one is left out. */
    List<SecurityMovementEntity> findByEmailAndVoidedFalse(String email);

    /** Distinct stock codes across every user's movements, ever credited (W-540q2). */
    @Query("SELECT DISTINCT m.stockCode FROM SecurityMovementEntity m WHERE m.stockCode IS NOT NULL")
    List<String> findDistinctStockCodes();

    /** Distinct ISINs across every user's movements, ever credited (W-540q2). */
    @Query("SELECT DISTINCT m.isin FROM SecurityMovementEntity m WHERE m.isin IS NOT NULL")
    List<String> findDistinctIsins();

    void deleteByEmail(String email);
}
