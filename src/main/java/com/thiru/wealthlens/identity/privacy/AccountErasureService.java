package com.thiru.wealthlens.identity.privacy;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.modulith.NamedInterface;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Erasure of a whole account (Digital Personal Data Protection Act, 2023 s.8(7)(a), s.12(3); W-237d). A request holds the
 * account at once; once Rules r.8(3)'s year from it has passed, every {@link PersonalDataHolder} erases what it stores. An
 * account whose purpose has lapsed is erased at once, with the lapse recorded as its request (W-249). Nothing
 * is kept for another law: none binds WealthLens to keep a person's records (W-237d C5a).
 */
@Service
@Log4j2
@Transactional
@RequiredArgsConstructor
@NamedInterface(name = "erasure", propagate = false)
public class AccountErasureService {

    private final AccountErasureRequestRepository requests;
    private final List<PersonalDataHolder> holders;
    private final AuthorErasure authorErasure;
    private final PrivacySettings privacy;
    private final RegisteredUsers registeredUsers;
    private final Clock clock;

    /** Holds the account; asking again while held returns the same receipt. */
    public AccountErasureReceipt request(String email) {
        Optional<AccountErasureRequest> open = requests.findByEmailAndErasedAtIsNull(email);
        if (open.isPresent()) {
            return receipt(open.get());
        }
        AccountErasureRequest saved = open(email, LocalDateTime.now(clock.withZone(ZoneOffset.UTC)), ErasureCause.REQUESTED);
        log.info("Account erasure {} requested; held until {}", saved.getId(), erasedFrom(saved));
        return receipt(saved);
    }

    private AccountErasureRequest open(String email, LocalDateTime requestedAt, ErasureCause cause) {
        AccountErasureRequest request = new AccountErasureRequest();
        request.setEmail(email);
        request.setRequestedAt(requestedAt);
        request.setCause(cause);
        AccountErasureRequest saved = requests.save(request);
        holders.forEach(holder -> holder.hold(email, requestedAt));
        return saved;
    }

    /** The latest request for the account. */
    public AccountErasureReceipt receipt(String email) {
        return requests.findFirstByEmailOrderByRequestedAtDesc(email).map(this::receipt)
                .orElseThrow(() -> PrivacyRefusal.of(PrivacyRefusal.Reason.NO_ERASURE_REQUESTED, "No erasure was requested for " + email));
    }

    /** Every account waiting to be erased, the longest waiting first (W-831). Only the page's number and size are read. */
    @Transactional(readOnly = true)
    public Page<AccountErasureReceipt> waiting(Pageable pageable) {
        return requests.findByErasedAtIsNullOrderByRequestedAtAscIdAsc(PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()))
                .map(this::receipt);
    }

    /** Requests asked for whose hold has passed by {@code nowUtc}, not yet erased. */
    public List<AccountErasureRequest> due(LocalDateTime nowUtc) {
        return requests.findByErasedAtIsNullAndRequestedAtLessThanEqual(nowUtc.minus(privacy.erasureHold())).stream()
                .filter(request -> request.getCause() == ErasureCause.REQUESTED).toList();
    }

    /**
     * Opens a request for each account not signed in to for {@code purpose-lapse} by {@code nowUtc} (Act s.8(7)(a); W-249
     * C3a) and holds it, then returns every lapse request not yet erased, those a failed run left open included. Nothing is
     * held for a year first: the settings refuse a lapse no longer than r.8(3)'s year, so it has already passed since the last
     * processing. An account with a request open is left to that request. Each account first counts from {@code nowUtc} if no
     * sign-in is recorded (C2a).
     */
    public List<AccountErasureRequest> lapsed(LocalDateTime nowUtc) {
        registeredUsers.startCounting(nowUtc);
        for (LastSignIn signIn : registeredUsers.signedInLastBy(nowUtc.minus(privacy.purposeLapse()))) {
            if (!requests.existsByEmailAndErasedAtIsNull(signIn.email())) {
                open(signIn.email(), signIn.signedInAt().plus(privacy.purposeLapse()), ErasureCause.PURPOSE_LAPSED);
            }
        }
        return requests.findByErasedAtIsNullAndCause(ErasureCause.PURPOSE_LAPSED);
    }

    public void erase(AccountErasureRequest request, LocalDateTime nowUtc) {
        holders.forEach(holder -> holder.erase(request.getEmail()));
        request.setErasedAt(nowUtc);
        requests.saveAndFlush(request);
        // Last, since saving the request writes back the author it was read with
        authorErasure.erase(request.getEmail());
        log.info("Account erasure {} done", request.getId());
    }

    /**
     * Applies again, after a restore, what the restored snapshot does not hold (W-237f C2a′): each account erased at or after
     * {@code snapshotTakenAt} is erased again, keeping the first {@code erased_at}; each asked for then and still held is held
     * again; and each module applies its own part-erasures. An erasure before the snapshot is left alone: the snapshot already
     * reflects it, and the email may since belong to a new account. A second call changes nothing.
     */
    public ReappliedErasures reapply(ErasureReapplication reapplication) {
        LocalDateTime snapshotTakenAt = Optional.ofNullable(reapplication).map(ErasureReapplication::snapshotTakenAt)
                .orElseThrow(() -> new BadRequestException("Give the restored snapshot's time, snapshotTakenAt"));
        if (snapshotTakenAt.isAfter(LocalDateTime.now(clock.withZone(ZoneOffset.UTC)))) {
            throw PrivacyRefusal.of(PrivacyRefusal.Reason.SNAPSHOT_TIME_IN_FUTURE,
                    "The snapshot's time " + snapshotTakenAt + " is in the future");
        }
        List<String> erased = requests.findByErasedAtGreaterThanEqual(snapshotTakenAt).stream()
                .map(AccountErasureRequest::getEmail).distinct().toList();
        erased.forEach(email -> {
            holders.forEach(holder -> holder.erase(email));
            authorErasure.erase(email);
        });
        List<AccountErasureRequest> open = requests.findByErasedAtIsNullAndRequestedAtGreaterThanEqual(snapshotTakenAt);
        open.forEach(request -> holders.forEach(holder -> holder.hold(request.getEmail(), request.getRequestedAt())));
        List<String> parts = holders.stream().flatMap(holder -> holder.reapply(snapshotTakenAt).stream()).toList();
        log.info("Erasures since {} applied again: {} accounts erased, {} held, {} parts", snapshotTakenAt, erased.size(),
                open.size(), parts.size());
        return new ReappliedErasures(snapshotTakenAt, erased, open.stream().map(AccountErasureRequest::getEmail).toList(),
                parts);
    }

    private LocalDateTime erasedFrom(AccountErasureRequest request) {
        if (request.getCause() == ErasureCause.PURPOSE_LAPSED) {
            return request.getRequestedAt();
        }
        return request.getRequestedAt().plus(privacy.erasureHold());
    }

    private AccountErasureReceipt receipt(AccountErasureRequest request) {
        return new AccountErasureReceipt(request.getEmail(), request.getRequestedAt(), erasedFrom(request),
                Optional.ofNullable(request.getErasedAt()), privacy.contact());
    }
}
