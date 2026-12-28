package com.thiru.wealthlens.tax.planning.profile;

import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderMoved;
import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AccountHolderRefusalReason;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.planning.protection.ReadSubject;
import com.thiru.wealthlens.tax.planning.protection.TaxAccessLog;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Taxpayer profiles, each read and written only through the account that owns it. Logs carry ids, never a PAN ({@code DR 14} O1.1). */
@Service
@Log4j2
@Transactional
@RequiredArgsConstructor
public class TaxProfileService {

    static final String HOLDER_TAKEN = "Another profile of this account already names this account holder";
    private static final String PAN_INDEX = "tax_profiles_pan_idx";
    private static final String HOLDER_INDEX = "tax_profiles_account_holder_idx";

    private final TaxpayerProfileRepository taxpayerProfileRepository;
    private final AccountHolders accountHolders;
    private final TaxAccessLog taxAccessLog;

    public TaxpayerProfile create(String email, TaxpayerProfileRequest request) {
        TaxpayerProfile profile = request.applyTo(new TaxpayerProfile());
        profile.setId(UUID.randomUUID().toString());
        profile.setNewlyCreated(true);
        profile.setEmail(email);
        return save(profile);
    }

    /** Every profile of the account, each read recorded: a profile carries disability ({@code DR 14} O1.1). */
    public List<TaxpayerProfile> all(String email) {
        List<TaxpayerProfile> profiles = taxpayerProfileRepository.findByEmail(email).stream().filter(TaxProfileService::isActive)
                .toList();
        profiles.forEach(profile -> taxAccessLog.record(email, ReadSubject.PROFILE, profile.getId()));
        return profiles;
    }

    /** {@link #owned}, for showing to the user, so the read is recorded ({@code DR 14} O1.1). */
    public TaxpayerProfile read(String email, String profileId) {
        TaxpayerProfile profile = owned(email, profileId);
        taxAccessLog.record(email, ReadSubject.PROFILE, profileId);
        return profile;
    }

    /**
     * The profile, if this account owns it and it is not held for erasure.
     *
     * @throws BadRequestException otherwise, saying the same whether it is absent, another account's or held for erasure
     */
    @Transactional(readOnly = true)
    public TaxpayerProfile owned(String email, String profileId) {
        return taxpayerProfileRepository.findById(profileId)
                .filter(profile -> email.equals(profile.getEmail()))
                .filter(TaxProfileService::isActive)
                .orElseThrow(() -> new BadRequestException("This account holds no such profile"));
    }

    /** Two nominations must take turns even when the profile has no bank accounts yet. */
    void lockForRefundNomination(String email, String profileId) {
        taxpayerProfileRepository.findLockedByIdAndEmail(profileId, email)
                .filter(TaxProfileService::isActive)
                .orElseThrow(() -> new BadRequestException("This account holds no such profile"));
    }

    public TaxpayerProfile replace(String email, String profileId, TaxpayerProfileRequest request) {
        return save(request.applyTo(owned(email, profileId)));
    }

    /**
     * Holds the profile for erasure from {@code requestedAt} (UTC; W-235): from then it reads as absent, and its PAN may be
     * registered again, since the PAN's unique index covers only profiles not held (W-428c, D-1039). The PAN stays until the
     * profile is erased.
     */
    public TaxpayerProfile holdForErasure(String email, String profileId, LocalDateTime requestedAt) {
        TaxpayerProfile profile = owned(email, profileId);
        profile.setErasureRequestedAt(requestedAt);
        TaxpayerProfile held = taxpayerProfileRepository.save(profile);
        log.info("Held taxpayer profile {} for erasure", held.getId());
        return held;
    }

    /**
     * A merged account holder's profile names the holder it was merged into (W-502a, D-1273 C4a); where both are named by a
     * profile, the merge is refused, since one holder's trades cannot be two people's.
     */
    @EventListener
    public void moveHolder(AccountHolderMoved moved) {
        List<TaxpayerProfile> merged = taxpayerProfileRepository.findByEmailAndAccountHolderId(moved.email(), moved.fromId());
        if (merged.isEmpty()) {
            return;
        }
        boolean intoNamed = taxpayerProfileRepository.findByEmailAndAccountHolderId(moved.email(), moved.toId()).stream()
                .anyMatch(TaxProfileService::isActive);
        if (intoNamed && merged.stream().anyMatch(TaxProfileService::isActive)) {
            throw AccountHolderRefusal.of(AccountHolderRefusalReason.BOTH_HAVE_TAX_PROFILE, "Both holders are named by a tax profile; change one profile's holder before merging");
        }
        merged.forEach(profile -> profile.setAccountHolderId(moved.toId()));
        taxpayerProfileRepository.saveAll(merged);
    }

    private static boolean isActive(TaxpayerProfile profile) {
        return profile.getErasureRequestedAt() == null;
    }

    /**
     * Saves and flushes, so the two unique indexes refuse here rather than at commit: a PAN, and an account holder named by another
     * active profile of the account (W-485, D-1272 C3a; an index since W-481, so two saves at once cannot both pass). Only those
     * refusals are the caller's; any other integrity failure is rethrown as the server's (W-481, as W-395d for employers).
     */
    private TaxpayerProfile save(TaxpayerProfile profile) {
        // The holder is one of the login's (W-502a)
        if (profile.getAccountHolderId() != null) {
            accountHolders.requireOnFile(profile.getEmail(), profile.getAccountHolderId());
        }
        try {
            TaxpayerProfile saved = taxpayerProfileRepository.saveAndFlush(profile);
            log.info("Saved taxpayer profile {}", saved.getId());
            return saved;
        } catch (DataIntegrityViolationException e) {
            String refusal = String.valueOf(e.getMostSpecificCause().getMessage());
            if (refusal.contains(HOLDER_INDEX)) {
                throw ProfileRefusal.of(ProfileRefusal.Reason.HOLDER_TAKEN, HOLDER_TAKEN);
            }
            if (refusal.contains(PAN_INDEX)) {
                throw ProfileRefusal.of(ProfileRefusal.Reason.PAN_ON_FILE,
                        "A profile already holds the PAN " + new Pan(profile.getPan()).masked());
            }
            throw e;
        }
    }
}
