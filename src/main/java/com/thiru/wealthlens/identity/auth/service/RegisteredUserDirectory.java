package com.thiru.wealthlens.identity.auth.service;

import com.thiru.wealthlens.identity.auth.dto.RegisteredAccount;
import com.thiru.wealthlens.identity.auth.entity.UserDetail;
import com.thiru.wealthlens.identity.auth.repository.UserDetailsRepository;
import com.thiru.wealthlens.identity.privacy.HeldAccounts;
import com.thiru.wealthlens.identity.privacy.LastSignIn;
import com.thiru.wealthlens.identity.privacy.RegisteredUsers;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Every registered account's email, for a breach notice addressed to everyone (W-237c), and when each was last signed in to,
 * for erasure once its purpose lapses (W-249), and the list an admin finds one in (W-877). Ported to PostgreSQL in W-337c1 (D-941).
 */
@Service
@RequiredArgsConstructor
public class RegisteredUserDirectory implements RegisteredUsers {

    private final UserDetailsRepository repository;
    private final HeldAccounts heldAccounts;

    @Override
    public List<String> emails() {
        return repository.findAll().stream().map(UserDetail::getEmail).toList();
    }

    /**
     * The accounts, by email. Only the page's number and size are read.
     *
     * @param search kept where the email contains it, whatever its case; none keeps every one
     */
    @Transactional(readOnly = true)
    public Page<RegisteredAccount> accounts(Optional<String> search, Pageable pageable) {
        Page<UserDetail> page = repository.search(search.orElse("").strip().toLowerCase(Locale.ROOT),
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
        Set<String> held = heldAccounts.among(page.map(UserDetail::getEmail).toList());
        return page.map(user -> new RegisteredAccount(user.getEmail(), user.getLastSignedInAt(), held.contains(user.getEmail())));
    }

    /** A targeted update, so a sign-in never overwrites a password changed at the same moment. */
    @Transactional
    public void recordSignIn(String email, LocalDateTime atUtc) {
        repository.recordSignIn(email, atUtc);
    }

    /** A targeted update by email, refusing when no login holds that email (W-369). */
    @Transactional
    public void storePassword(String email, String hash) {
        int matched = repository.storePassword(email, hash);
        if (matched != 1) {
            throw new IllegalStateException("No login holds this email to store its password");
        }
    }

    @Override
    @Transactional
    public void startCounting(LocalDateTime nowUtc) {
        repository.startCounting(nowUtc);
    }

    @Override
    public List<LastSignIn> signedInLastBy(LocalDateTime cutoffUtc) {
        return repository.findByLastSignedInAtLessThanEqual(cutoffUtc).stream()
                .map(user -> new LastSignIn(user.getEmail(), user.getLastSignedInAt())).toList();
    }
}
