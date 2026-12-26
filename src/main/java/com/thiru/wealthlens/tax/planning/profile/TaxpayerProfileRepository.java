package com.thiru.wealthlens.tax.planning.profile;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface TaxpayerProfileRepository extends JpaRepository<TaxpayerProfile, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TaxpayerProfile> findLockedByIdAndEmail(String id, String email);

    /** Every profile of an account. */
    List<TaxpayerProfile> findByEmail(String email);

    /** The account's profiles that name {@code accountHolder} as theirs (W-485). */
    List<TaxpayerProfile> findByEmailAndAccountHolderId(String email, String accountHolderId);

    /** Profiles held for erasure whose request was made at or before the given time (UTC). */
    List<TaxpayerProfile> findByErasureRequestedAtLessThanEqual(LocalDateTime requestedBy);

    /** Every profile held for erasure. */
    List<TaxpayerProfile> findByErasureRequestedAtIsNotNull();

    /** The ids of the profiles held for erasure: nothing may process them (W-235). */
    default Set<String> idsHeldForErasure() {
        return findByErasureRequestedAtIsNotNull().stream().map(TaxpayerProfile::getId).collect(Collectors.toSet());
    }
}
