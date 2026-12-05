package com.thiru.wealthlens.taxplanning.profile;

import com.thiru.wealthlens.portfolio.dto.AccountHolderMoved;
import com.thiru.wealthlens.portfolio.service.AccountHolders;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.taxplanning.protection.ReadSubject;
import com.thiru.wealthlens.taxplanning.protection.TaxAccessLog;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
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
        if (!moved.isMerge()) {
            return;
        }
        List<TaxpayerProfile> merged = taxpayerProfileRepository.findByEmailAndAccountHolderId(moved.email(), moved.fromId());
        if (merged.isEmpty()) {
            return;
        }
        boolean intoNamed = taxpayerProfileRepository.findByEmailAndAccountHolderId(moved.email(), moved.toId()).stream()
                .anyMatch(TaxProfileService::isActive);
        if (intoNamed && merged.stream().anyMatch(TaxProfileService::isActive)) {
            throw new BadRequestException("Both holders are named by a tax profile; change one profile's holder before merging");
        }
        merged.forEach(profile -> profile.setAccountHolderId(moved.toId()));
        taxpayerProfileRepository.saveAll(merged);
    }

    private static boolean isActive(TaxpayerProfile profile) {
        return profile.getErasureRequestedAt() == null;
    }

    private TaxpayerProfile save(TaxpayerProfile profile) {
        if (profile.isHoldsPortfolio() && taxpayerProfileRepository.findByEmailAndHoldsPortfolioTrue(profile.getEmail()).stream()
                .filter(TaxProfileService::isActive).anyMatch(holder -> !holder.getId().equals(profile.getId()))) {
            throw new BadRequestException("Another profile of this account already holds its portfolio");
        }
        // The profile holding the portfolio and naming no holder is taxed on the login's own, as V37 set for stored ones (W-502a)
        if (profile.isHoldsPortfolio() && profile.getAccountHolderId() == null) {
            profile.setAccountHolderId(accountHolders.own(profile.getEmail()).getId());
        }
        // The holder is one of the login's (W-502a), named by no other profile (W-485, D-1272 C3a; an index is W-481's)
        if (profile.getAccountHolderId() != null) {
            accountHolders.resolve(profile.getEmail(), Optional.of(profile.getAccountHolderId()));
            if (taxpayerProfileRepository.findByEmailAndAccountHolderId(profile.getEmail(), profile.getAccountHolderId()).stream()
                    .filter(TaxProfileService::isActive).anyMatch(other -> !other.getId().equals(profile.getId()))) {
                throw new BadRequestException(HOLDER_TAKEN);
            }
        }
        try {
            // Flushed here, so the unique index refuses a taken PAN inside this catch rather than at commit
            TaxpayerProfile saved = taxpayerProfileRepository.saveAndFlush(profile);
            log.info("Saved taxpayer profile {}", saved.getId());
            return saved;
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("A profile already holds the PAN " + new Pan(profile.getPan()).masked());
        }
    }
}
