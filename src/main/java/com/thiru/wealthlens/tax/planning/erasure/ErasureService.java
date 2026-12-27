package com.thiru.wealthlens.tax.planning.erasure;

import com.thiru.wealthlens.identity.privacy.PrivacySettings;
import com.thiru.wealthlens.tax.planning.profile.ProfileErasure;
import com.thiru.wealthlens.tax.planning.profile.ProfileErasureRepository;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileService;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfile;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A user's request to erase a profile (Digital Personal Data Protection Act, 2023 s.12(3); W-235). The request stops all processing at
 * once; the retention purge erases the profile once the hold has passed. The request is also recorded apart from the profile, so
 * that a restore from an older snapshot cannot undo it (W-237f).
 */
@Service
@Transactional
@RequiredArgsConstructor
public class ErasureService {

    private final TaxProfileService taxProfileService;
    private final ProfileErasureRepository erasures;
    private final PrivacySettings privacy;
    private final Clock clock;

    public ErasureReceipt request(String email, String profileId) {
        LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
        TaxpayerProfile held = taxProfileService.holdForErasure(email, profileId, now);
        ProfileErasure erasure = new ProfileErasure();
        erasure.setEmail(email);
        erasure.setProfileId(held.getId());
        erasure.setRequestedAt(now);
        erasures.save(erasure);
        return receiptOf(erasure);
    }

    /**
     * The receipt of every profile this user asked to erase, latest first, since a held profile is on no list its user could find it
     * by (W-756). Each stays until a year after its erasure.
     */
    @Transactional(readOnly = true)
    public List<ErasureReceipt> receipts(String email) {
        return erasures.findByEmailOrderByRequestedAtDescIdAsc(email).stream().map(this::receiptOf).toList();
    }

    private ErasureReceipt receiptOf(ProfileErasure erasure) {
        return new ErasureReceipt(erasure.getProfileId(), erasure.getRequestedAt(), erasure.getRequestedAt().plus(privacy.erasureHold()),
                ErasureReceipt.ERASED, ErasureReceipt.HELD, Optional.ofNullable(erasure.getErasedAt()), privacy.contact());
    }
}
