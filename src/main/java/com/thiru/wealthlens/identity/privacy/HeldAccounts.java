package com.thiru.wealthlens.identity.privacy;

import java.util.Collection;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.modulith.NamedInterface;
import org.springframework.stereotype.Component;

/**
 * Whether an account is held for erasure (W-237d C3a): asked, not yet erased. Sign-in, every token and billing ask this,
 * so a request stops processing at once while the data waits out Rules r.8(3)'s year. Kept apart from
 * {@link AccountErasureService} because the sign-in path must not depend on every module's holder.
 */
@Component
@RequiredArgsConstructor
@NamedInterface(name = "erasure", propagate = false)
public class HeldAccounts {

    private final AccountErasureRequestRepository requests;

    public boolean contains(String email) {
        return requests.existsByEmailAndErasedAtIsNull(email);
    }

    /** Those of {@code emails} that are held, in one read (W-877). */
    public Set<String> among(Collection<String> emails) {
        return requests.findByEmailInAndErasedAtIsNull(emails).stream().map(AccountErasureRequest::getEmail).collect(Collectors.toSet());
    }
}
