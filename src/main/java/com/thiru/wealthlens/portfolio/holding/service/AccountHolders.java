package com.thiru.wealthlens.portfolio.holding.service;

import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderMoved;
import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AccountHolderRefusalReason;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.repository.AccountHolderRepository;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.NamedInterface;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * A login's account holders (W-502a, D-1273): the one place a holder is named in words. A request names its holder by id; only a
 * name a person typed in a spreadsheet cell is matched here, ignoring case and spacing, so "self" and "Self " are one holder and a
 * name no holder has is refused instead of starting a holding of its own. Refusals never repeat the name, since a 400 is logged.
 */
@Service
@Log4j2
@Transactional
@RequiredArgsConstructor
@NamedInterface(name = "holdings", propagate = false)
public class AccountHolders {

    /** What the login's own holder is called until its owner renames it. */
    public static final String OWN_NAME = "Self";

    static final String UNKNOWN = "No account holder of this account has that id; GET /api/v1/me/portfolio/account-holders lists them";
    static final String TAKEN = "This account already has an account holder of that name";
    static final String NOT_REGISTERED = "names an account holder this account has not registered;"
            + " register it at POST /api/v1/me/portfolio/account-holders";
    static final String OWN_MERGED = "The account's own holder cannot be merged into another";
    static final String SELF_MERGED = "A holder cannot be merged into itself";

    private final AccountHolderRepository accountHolderRepository;
    private final ImportFileReads importFileReads;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    /** The name as holders are compared: case and runs of spaces ignored, as the register's unique index compares them. */
    static String folded(String name) {
        return name.replaceAll("\\s+", " ").strip().toLowerCase(Locale.ROOT);
    }

    /** Every holder of the login, its own first. */
    public List<AccountHolderEntity> list(String email) {
        own(email);
        return accountHolderRepository.findByEmail(email).stream()
                .sorted(Comparator.comparing((AccountHolderEntity holder) -> !holder.isOwn()).thenComparing(AccountHolderEntity::getName))
                .toList();
    }

    /**
     * Each holder's name by its id, for an answer that shows the holders of the rows it lists (W-502b): rows keep only the id, so
     * a rename shows on every row at once. Ids of any login, since an admin list spans logins.
     */
    @Transactional(readOnly = true)
    public Map<String, String> names(Collection<String> holderIds) {
        return accountHolderRepository.findAllById(Set.copyOf(holderIds)).stream()
                .collect(Collectors.toMap(AccountHolderEntity::getId, AccountHolderEntity::getName));
    }

    /** The login's own holder, made on first use. */
    public AccountHolderEntity own(String email) {
        Optional<AccountHolderEntity> own = accountHolderRepository.findByEmailAndOwnTrue(email);
        if (own.isPresent()) {
            return own.get();
        }
        String id = UUID.randomUUID().toString();
        LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
        if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            accountHolderRepository.createOwnApartUnlessPresent(id, email, OWN_NAME, now);
        } else {
            accountHolderRepository.createOwnUnlessPresent(id, email, OWN_NAME, now);
        }
        return accountHolderRepository.findByEmailAndOwnTrue(email)
                .orElseThrow(() -> new IllegalStateException("The login's own account holder was not made"));
    }

    /** The holder a request names by id; none named is the login's own. */
    public AccountHolderEntity resolve(String email, Optional<String> holderId) {
        Optional<String> named = holderId.map(String::strip).filter(id -> !id.isEmpty());
        if (named.isEmpty()) {
            return own(email);
        }
        String id = named.get();
        return importFileReads.holder(email, id, () ->
                accountHolderRepository.findByIdAndEmail(id, email).orElseThrow(() -> AccountHolderRefusal.of(AccountHolderRefusalReason.NOT_ON_FILE, UNKNOWN)));
    }

    /** The one holder an answer is asked for, by id; empty when none is named, and the answer then covers every holder of the login (W-708). */
    public Optional<String> narrowedTo(String email, Optional<String> holderId) {
        return holderId.filter(id -> !id.isBlank()).map(id -> resolve(email, Optional.of(id)).getId());
    }

    /** Refuses an id that names no holder of the login, for a module that keeps the id alone (W-693). */
    public void requireOnFile(String email, String holderId) {
        resolve(email, Optional.of(holderId));
    }

    /** Names a trade's holder on it, by id and by the register's name: the id the request gave, or the login's own. */
    public AccountHolderEntity apply(String email, AssetRequest request) {
        AccountHolderEntity holder = resolve(email, Optional.ofNullable(request.getAccountHolderId()));
        request.setAccountHolderId(holder.getId());
        request.setAccountHolder(holder.getName());
        return holder;
    }

    /**
     * The holder a spreadsheet row names in words, matched ignoring case and spacing; a blank cell is the login's own.
     *
     * @param where the row, as the refusal names it
     */
    public AccountHolderEntity byName(String email, String written, String where) {
        if (written == null || written.isBlank()) {
            return own(email);
        }
        String wanted = folded(written);
        return list(email).stream().filter(holder -> folded(holder.getName()).equals(wanted)).findFirst()
                .orElseThrow(() -> new BadRequestException(where + " " + NOT_REGISTERED));
    }

    public AccountHolderEntity register(String email, String name) {
        own(email);
        requireFree(email, name, Optional.empty());
        AccountHolderEntity holder = new AccountHolderEntity();
        holder.setEmail(email);
        holder.setName(name.strip());
        return accountHolderRepository.save(holder);
    }

    /** Renames a holder: rows name it by id, so the register's row is the only one that changes (W-502b). */
    public AccountHolderEntity rename(String email, String holderId, String name) {
        AccountHolderEntity holder = resolve(email, Optional.of(holderId));
        requireFree(email, name, Optional.of(holder.getId()));
        holder.setName(name.strip());
        return accountHolderRepository.save(holder);
    }

    /**
     * Moves every row naming one holder to another and removes the first (D-1273 C4a): two spellings the register kept apart
     * become one holder. Run again, it finds no such holder and changes nothing.
     */
    public AccountHolderEntity merge(String email, String holderId, String intoId) {
        AccountHolderEntity merged = resolve(email, Optional.of(holderId));
        AccountHolderEntity into = resolve(email, Optional.of(intoId));
        if (merged.isOwn()) {
            throw AccountHolderRefusal.of(AccountHolderRefusalReason.OWN_ENTRY, OWN_MERGED);
        }
        if (merged.getId().equals(into.getId())) {
            throw AccountHolderRefusal.of(AccountHolderRefusalReason.SAME_PERSON, SELF_MERGED);
        }
        events.publishEvent(new AccountHolderMoved(email, merged.getId(), into.getId()));
        accountHolderRepository.delete(merged);
        log.info("Account holder {} merged into {}", merged.getId(), into.getId());
        return into;
    }

    public void deleteByEmail(String email) {
        accountHolderRepository.deleteByEmail(email);
    }

    private void requireFree(String email, String name, Optional<String> renamed) {
        String wanted = folded(name);
        boolean taken = accountHolderRepository.findByEmail(email).stream()
                .filter(holder -> renamed.filter(holder.getId()::equals).isEmpty())
                .anyMatch(holder -> folded(holder.getName()).equals(wanted));
        if (taken) {
            throw AccountHolderRefusal.of(AccountHolderRefusalReason.NAME_TAKEN, TAKEN);
        }
    }
}
