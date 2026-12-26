package com.thiru.wealthlens.portfolio.profitloss.repository;

import com.thiru.wealthlens.portfolio.profitloss.entity.ProfitAndLossEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface ProfitAndLossRepository extends JpaRepository<ProfitAndLossEntity, String> {
    Optional<ProfitAndLossEntity> findByEmailAndAccountHolderIdAndFinancialYear(String email, String accountHolderId,
            String financialYear);

    List<ProfitAndLossEntity> findAllByEmail(String email);

    List<ProfitAndLossEntity> findByEmailAndAccountHolderId(String email, String accountHolderId);

    List<ProfitAndLossEntity> findByEmailAndFinancialYear(String email, String financialYear);

    /** The years with a stored profit and loss, newest first: one holder's, or every holder's where the id is null (W-728). */
    @Query("SELECT DISTINCT p.financialYear FROM ProfitAndLossEntity p WHERE p.email = :email"
            + " AND (:accountHolderId IS NULL OR p.accountHolderId = :accountHolderId) ORDER BY p.financialYear DESC")
    List<String> findFinancialYears(@Param("email") String email, @Param("accountHolderId") String accountHolderId);

    @Transactional
    void deleteByEmail(String email);
}
