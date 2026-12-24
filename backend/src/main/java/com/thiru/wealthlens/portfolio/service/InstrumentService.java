package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.BondFacts;
import com.thiru.wealthlens.portfolio.dto.InstrumentResponse;
import com.thiru.wealthlens.portfolio.dto.enums.BusinessTrustKind;
import com.thiru.wealthlens.portfolio.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.entity.InstrumentEntity;
import com.thiru.wealthlens.portfolio.repository.InstrumentAliasRepository;
import com.thiru.wealthlens.portfolio.repository.InstrumentRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The instruments themselves (W-650, D-1631): the one place that says what a stock code is. A code enters when an identifier of it is
 * registered, not yet confirmed; {@link InstrumentConfirmationService} holds what the owner then says of it.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class InstrumentService {

    private final InstrumentRepository instrumentRepository;
    private final InstrumentAliasRepository instrumentAliasRepository;

    /** Adds each code not on file, with nothing known of it but the code. */
    public void addMissing(Collection<String> stockCodes) {
        Set<String> onFile = instrumentRepository.findAllById(stockCodes).stream().map(InstrumentEntity::getStockCode)
                .collect(Collectors.toSet());
        List<InstrumentEntity> missing = stockCodes.stream().distinct().filter(code -> !onFile.contains(code))
                .map(InstrumentEntity::of).toList();
        // Written at once: the identifiers saved next reference these rows
        instrumentRepository.saveAllAndFlush(missing);
    }

    /** Every instrument with its identifiers, by stock code. */
    @Transactional(readOnly = true)
    public Page<InstrumentResponse> instruments(Pageable pageable) {
        Page<InstrumentEntity> page = instrumentRepository.findAll(
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by("stockCode")));
        Map<String, List<InstrumentAliasEntity>> aliases = instrumentAliasRepository
                .findByStockCodeIn(page.map(InstrumentEntity::getStockCode).toList()).stream()
                .collect(Collectors.groupingBy(InstrumentAliasEntity::getStockCode));
        return page.map(instrument -> InstrumentResponse.of(instrument, aliases.getOrDefault(instrument.getStockCode(), List.of())));
    }

    /** A bond's facts; empty when the owner has not stated them. */
    @Transactional(readOnly = true)
    public Optional<BondFacts> bondFactsOf(String stockCode) {
        return instrumentRepository.findById(stockCode).flatMap(InstrumentEntity::bondFacts);
    }

    /** Which business trust the instrument is a unit of; empty for every other kind, and while its kind is not on file. */
    @Transactional(readOnly = true)
    public Optional<BusinessTrustKind> businessTrustKindOf(String stockCode) {
        return instrumentRepository.findById(stockCode).map(InstrumentEntity::getKind).flatMap(InstrumentKind::businessTrust);
    }

    /** The day on file alone; empty when the owner has not stated one. */
    @Transactional(readOnly = true)
    public Optional<LocalDate> maturityOnFile(String stockCode) {
        return instrumentRepository.findById(stockCode).map(InstrumentEntity::getMaturesOn);
    }

    /**
     * The day the instrument matures: the one on file, or the one a trade or lot recorded; empty where neither is known.
     *
     * @throws BadRequestException where the two differ, since either could be the wrong one
     */
    @Transactional(readOnly = true)
    public Optional<LocalDate> maturityOf(String stockCode, Optional<LocalDate> recorded) {
        Optional<LocalDate> onFile = maturityOnFile(stockCode);
        if (onFile.isPresent() && recorded.isPresent() && !onFile.equals(recorded)) {
            throw new BadRequestException(stockCode + " is on file as maturing on " + onFile.get() + ", but a trade of it says "
                    + recorded.get() + "; correct the one that is wrong");
        }
        return onFile.or(() -> recorded);
    }

    /**
     * Puts the new code on file under its new name, with all that is known of the old, before the old code's rows move to it.
     *
     * @throws IllegalArgumentException where both codes are on file and state a fact differently, since one would be lost
     */
    void openFor(String stockCode, String toStockCode, String toStockName) {
        Optional<InstrumentEntity> old = instrumentRepository.findById(stockCode);
        Optional<InstrumentEntity> kept = instrumentRepository.findById(toStockCode).or(() -> old.map(from -> InstrumentEntity.of(toStockCode)));
        kept.ifPresent(instrument -> {
            old.ifPresent(from -> takeOver(from, instrument));
            instrument.setName(toStockName);
            instrumentRepository.saveAndFlush(instrument);
        });
    }

    private static void takeOver(InstrumentEntity from, InstrumentEntity to) {
        take(from, to, InstrumentEntity::getAssetType, InstrumentEntity::setAssetType);
        take(from, to, InstrumentEntity::getKind, InstrumentEntity::setKind);
        take(from, to, InstrumentEntity::getCategory, InstrumentEntity::setCategory);
        take(from, to, InstrumentEntity::getListed, InstrumentEntity::setListed);
        take(from, to, InstrumentEntity::getMarketLinked, InstrumentEntity::setMarketLinked);
        take(from, to, InstrumentEntity::getMaturesOn, InstrumentEntity::setMaturesOn);
        if (to.getConfirmedAt() == null && to.getKind() != null) {
            to.setConfirmedAt(from.getConfirmedAt());
        }
    }

    private static <T> void take(InstrumentEntity from, InstrumentEntity to, Function<InstrumentEntity, T> fact,
                                 BiConsumer<InstrumentEntity, T> setter) {
        T old = fact.apply(from);
        T kept = fact.apply(to);
        if (kept == null) {
            setter.accept(to, old);
        } else if (old != null && !old.equals(kept)) {
            throw new IllegalArgumentException(from.getStockCode() + " cannot become " + to.getStockCode() + ": one is on file as " + old
                    + ", the other as " + kept + ", and one would be lost; correct the wrong one first");
        }
    }

    /** Takes the old code off file once nothing names it. */
    void close(String stockCode) {
        instrumentRepository.findById(stockCode).ifPresent(instrumentRepository::delete);
    }
}
