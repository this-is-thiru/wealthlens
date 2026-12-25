package com.thiru.wealthlens.portfolio.charges.engine;

import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeContext;
import com.thiru.wealthlens.portfolio.charges.entity.ChargeInstrumentEntity;
import com.thiru.wealthlens.portfolio.charges.repository.ChargeInstrumentRepository;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentAliasesRegistered;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Finds the instrument's own charges and attributes as they stood on the trade date.
 *
 * <p>Simpler than the schedule resolver because there is nothing to rank — a profile is found by the
 * stock code (or, failing that, the ISIN the registry names for it on the trade date; W-452, W-521) and the only question is
 * which version was in force. Overlapping versions are a data error; the later start date is the one published second and wins, and two sharing a start date are
 * indistinguishable and refused.
 *
 * <p>An absent profile is not an error here. Blocking a quarterly upload because reference data has
 * not been loaded is the wrong trade; the engine records the gap instead.
 */
@Log4j2
@Component
@RequiredArgsConstructor
public class ChargeInstrumentResolver {

    private final ChargeInstrumentRepository chargeInstrumentRepository;
    private final InstrumentAliasService instrumentAliasService;
    private final Clock clock;

    private final ResolutionCache<InstrumentKey, ChargeInstrumentEntity> cache = new ResolutionCache<>(this::now);

    public Optional<ChargeInstrumentEntity> resolve(ChargeContext context) {
        if (context.stockCode() == null || context.stockCode().isBlank()) {
            // An account-level event such as an annual maintenance charge names no scrip.
            return Optional.empty();
        }
        return resolve(context.stockCode(), context.transactionDate());
    }

    /** The profile in force on a day other than the trade's, such as the day a lot was bought (W-303c). */
    public Optional<ChargeInstrumentEntity> resolve(String stockCode, LocalDate day) {
        return cache.get(new InstrumentKey(stockCode, day), this::select);
    }

    /** Called when an instrument profile is written, so the next trade sees the new version. */
    public void evictAll() {
        cache.clear();
    }

    private Instant now() {
        return clock.instant();
    }

    /** An alias registered may link a code to a profile by ISIN (W-452, D-1186 C2a); read once it is committed. */
    @TransactionalEventListener(fallbackExecution = true)
    public void onAliasesRegistered(InstrumentAliasesRegistered registered) {
        evictAll();
    }

    /**
     * The profile of the instrument traded: the one carrying the ISIN that was the code's on the trade date (W-452, W-521), so a fund held
     * under the person's own code meets its shipped profile and no other scheme's that happens to share the code (W-650f, D-1631); failing
     * that, the one carrying the code, as a profile entered without an ISIN does.
     */
    private Optional<ChargeInstrumentEntity> select(InstrumentKey key) {
        List<ChargeInstrumentEntity> candidates = byRegisteredIsin(key);
        if (candidates.isEmpty()) {
            candidates = chargeInstrumentRepository.findCandidates(key.stockCode(), key.transactionDate());
        }

        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        if (candidates.size() == 1) {
            return Optional.of(candidates.getFirst());
        }

        LocalDate latest = candidates.stream()
                .map(ChargeInstrumentEntity::getStartDate)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(null);

        List<ChargeInstrumentEntity> newest = candidates.stream()
                .filter(candidate -> Objects.equals(candidate.getStartDate(), latest))
                .toList();

        if (newest.size() > 1) {
            String ids = newest.stream().map(ChargeInstrumentEntity::getId).collect(Collectors.joining(", "));
            throw new BadRequestException("More than one instrument profile is in force for "
                    + key.stockCode() + " on " + key.transactionDate() + ": " + ids
                    + ". Close one of their validity windows.");
        }
        return Optional.of(newest.getFirst());
    }

    private List<ChargeInstrumentEntity> byRegisteredIsin(InstrumentKey key) {
        return instrumentAliasService.isinOn(key.stockCode(), key.transactionDate())
                .map(isin -> chargeInstrumentRepository.findCandidatesByIsin(List.of(isin), key.transactionDate()))
                .orElse(List.of());
    }

    private record InstrumentKey(String stockCode, LocalDate transactionDate) {
    }
}
