package com.thiru.wealthlens.portfolio.holding.repository;

import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface AccountHolderRepository extends JpaRepository<AccountHolderEntity, String> {

    List<AccountHolderEntity> findByEmail(String email);

    Optional<AccountHolderEntity> findByIdAndEmail(String id, String email);

    Optional<AccountHolderEntity> findByEmailAndOwnTrue(String email);

    /** The login's own holder, unless two first requests raced and the other made it ({@code account_holder_own_idx}). */
    @Modifying
    @Query(nativeQuery = true, value = "INSERT INTO portfolio.account_holders"
            + " (id, email, name, own, created_by, updated_by, created_at, updated_at)"
            + " VALUES (:id, :email, :name, true, :email, :email, :at, :at) ON CONFLICT (email) WHERE own DO NOTHING")
    void createOwnUnlessPresent(@Param("id") String id, @Param("email") String email, @Param("name") String name,
            @Param("at") LocalDateTime at);

    /** The same in a transaction of its own: a first request that only reads cannot write in the one it runs in (W-950). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    default void createOwnApartUnlessPresent(String id, String email, String name, LocalDateTime at) {
        createOwnUnlessPresent(id, email, name, at);
    }

    @Transactional
    void deleteByEmail(String email);
}
