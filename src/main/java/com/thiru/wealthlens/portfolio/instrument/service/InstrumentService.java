package com.thiru.wealthlens.portfolio.instrument.service;

import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.instrument.dto.BondFacts;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentChoice;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentEntryRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentLabel;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentResponse;
import com.thiru.wealthlens.portfolio.instrument.dto.StockMoveRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.Underlying;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentEntity;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentAliasRepository;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.exception.FieldFault;
import com.thiru.wealthlens.shared.exception.RequestRefusal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.modulith.NamedInterface;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The instruments themselves (W-650, D-1631): the one place that says what a stock code is. A stock, fund or bond
 * enters only with its kind, through {@link InstrumentConfirmationService} (W-782).
 */
@Service
@Transactional
@RequiredArgsConstructor
@NamedInterface(name = "instruments", propagate = false)
public class InstrumentService {

    private static final Set<AssetType> TYPES_WITH_A_KIND = Arrays.stream(InstrumentKind.values()).map(InstrumentKind::assetType)
            .collect(Collectors.toUnmodifiableSet());

    private final InstrumentRepository instrumentRepository;
    private final InstrumentAliasRepository instrumentAliasRepository;

    /**
     * Instruments with their identifiers, those still to be confirmed first, then by stock code (W-684).
     *
     * @param search kept where the code, the name or an identifier contains it, whatever its case
     * @param stockCodes kept where the code is one of these; empty keeps every one (W-696)
     */
    @Transactional(readOnly = true)
    public Page<InstrumentResponse> instruments(Optional<String> search, List<String> stockCodes, boolean unconfirmedOnly, Pageable pageable) {
        Page<InstrumentEntity> page = instrumentRepository.search(search.orElse("").strip().toLowerCase(Locale.ROOT), stockCodes.isEmpty(),
                stockCodes, unconfirmedOnly, TYPES_WITH_A_KIND, PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
        Map<String, List<InstrumentAliasEntity>> aliases = aliasesOf(page);
        return page.map(instrument -> InstrumentResponse.of(instrument, aliases.getOrDefault(instrument.getStockCode(), List.of())));
    }

    /**
     * The stocks, funds and bonds a user may pick from, by stock code: those with an ISIN on file (W-736). A deposit or a policy has none; it
     * goes on file with one user's trade, so it is never shown to another.
     *
     * @param search kept where the code, the name or an identifier contains it, whatever its case
     * @throws BadRequestException if nothing is searched for
     */
    @Transactional(readOnly = true)
    public Page<InstrumentChoice> choices(String search, Pageable pageable) {
        if (search.isBlank()) {
            throw RequestRefusal.inField("Parameter", "search", FieldFault.Reason.MISSING, "must be part of the stock's name, code or ISIN");
        }
        Page<InstrumentEntity> page = instrumentRepository.searchHavingIdentifier(search.strip().toLowerCase(Locale.ROOT),
                InstrumentAliasKind.ISIN, PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
        Map<String, List<InstrumentAliasEntity>> aliases = aliasesOf(page);
        return page.map(instrument -> InstrumentChoice.of(instrument, aliases.get(instrument.getStockCode()).stream()
                .filter(alias -> alias.getKind() == InstrumentAliasKind.ISIN).toList()));
    }

    private Map<String, List<InstrumentAliasEntity>> aliasesOf(Page<InstrumentEntity> page) {
        return instrumentAliasRepository.findByStockCodeIn(page.map(InstrumentEntity::getStockCode).toList()).stream()
                .collect(Collectors.groupingBy(InstrumentAliasEntity::getStockCode));
    }

    /**
     * Refuses a record of another type than its instrument's, before the database does. A deposit or a policy, which no list names, goes on
     * file with its first trade.
     *
     * @throws BadRequestException naming both types, or a security that is not on file
     */
    public void requireType(String stockCode, AssetType assetType) {
        Optional<InstrumentEntity> onFile = instrumentRepository.findById(stockCode);
        if (onFile.isEmpty()) {
            if (assetType.hasIsin()) {
                throw InstrumentRefusal.of(InstrumentRefusal.Reason.STOCK_NOT_ON_FILE, stockCode,
                        stockCode + " is not on file; confirm the instrument at " + InstrumentAliasService.CONFIRMATION_ROUTE);
            }
            InstrumentEntity instrument = InstrumentEntity.of(stockCode);
            instrument.setAssetType(assetType);
            instrumentRepository.saveAndFlush(instrument);
        } else if (onFile.get().getAssetType() != assetType) {
            throw InstrumentRefusal.assetTypeDiffers(stockCode, onFile.get().getAssetType(),
                    stockCode + " is on file as " + onFile.get().getAssetType() + ", so it cannot be recorded as " + assetType);
        }
    }

    /** @throws BadRequestException naming every code not on file, so nothing is stated of a stock nobody holds a record of */
    @Transactional(readOnly = true)
    public void requireOnFile(Set<String> stockCodes) {
        Set<String> unknown = new TreeSet<>(stockCodes);
        instrumentRepository.findAllById(stockCodes).forEach(instrument -> unknown.remove(instrument.getStockCode()));
        if (!unknown.isEmpty()) {
            throw InstrumentEntryRefusal.ofStocks(InstrumentEntryRefusal.Reason.STOCK_NOT_ON_FILE, List.copyOf(unknown), "Not on file: " + String.join(", ", unknown) + "; confirm each at "
                    + InstrumentAliasService.CONFIRMATION_ROUTE + ". Nothing was registered.");
        }
    }

    @Transactional(readOnly = true)
    public boolean isOnFile(String stockCode) {
        return instrumentRepository.existsById(stockCode);
    }

    /** {@link #requireType} for each stock the lots are of: an event can bring one its holder never traded. */
    public void requireTypes(Collection<AssetEntity> lots) {
        lots.stream().collect(Collectors.toMap(AssetEntity::getStockCode, AssetEntity::getAssetType, (first, _) -> first, TreeMap::new))
                .forEach(this::requireType);
    }

    /** A bond's facts; empty when the owner has not stated them. */
    @Transactional(readOnly = true)
    public Optional<BondFacts> bondFactsOf(String stockCode) {
        return instrumentRepository.findById(stockCode).flatMap(InstrumentEntity::bondFacts);
    }

    /** What the instrument is; empty when its kind is not on file. Read by id, so a trade that has just checked its type reads nothing again. */
    @Transactional(readOnly = true)
    public Optional<InstrumentKind> kindOf(String stockCode) {
        return instrumentRepository.findById(stockCode).map(InstrumentEntity::getKind);
    }

    /** What each instrument is, by stock code; one whose kind is not on file is left out. */
    @Transactional(readOnly = true)
    public Map<String, InstrumentKind> kindsOf(Collection<String> stockCodes) {
        return instrumentRepository.findAllById(stockCodes).stream().filter(instrument -> instrument.getKind() != null)
                .collect(Collectors.toMap(InstrumentEntity::getStockCode, InstrumentEntity::getKind));
    }

    /** What money put in each is in, by stock code; a fund nobody has asked about yet is left out (W-785). */
    @Transactional(readOnly = true)
    public Map<String, Underlying> underlyingsOf(Collection<String> stockCodes) {
        return instrumentRepository.findAllById(stockCodes).stream().filter(instrument -> instrument.underlying().isPresent())
                .collect(Collectors.toMap(InstrumentEntity::getStockCode, instrument -> instrument.underlying().orElseThrow()));
    }

    /** The name on file of each, by stock code; one with none is left out (W-840). */
    @Transactional(readOnly = true)
    public Map<String, String> namesOf(Collection<String> stockCodes) {
        return instrumentRepository.findAllById(stockCodes).stream().filter(instrument -> instrument.getName() != null)
                .collect(Collectors.toMap(InstrumentEntity::getStockCode, InstrumentEntity::getName));
    }

    /** Read the name and kind for a page of charges together (W-769, W-777). */
    @Transactional(readOnly = true)
    public Map<String, InstrumentLabel> labelsOf(Collection<String> stockCodes) {
        return instrumentRepository.findAllById(stockCodes).stream().collect(Collectors.toMap(InstrumentEntity::getStockCode,
                instrument -> new InstrumentLabel(instrument.getName(), instrument.getKind())));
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
            throw InstrumentRefusal.maturityDiffers(stockCode, onFile.get(), stockCode + " is on file as maturing on " + onFile.get() + ", but a trade of it says "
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
        if (from.getKind() == to.getKind()) {
            take(from, to, InstrumentEntity::getFundUnderlying, InstrumentEntity::setFundUnderlying);
        }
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
            throw StockMoveRefusal.of(StockMoveRefusal.Reason.FACTS_DIFFER, from.getStockCode(), to.getStockCode(),
                    from.getStockCode() + " cannot become " + to.getStockCode() + ": one is on file as " + old
                    + ", the other as " + kept + ", and one would be lost; correct the wrong one first");
        }
    }

    /** Takes the old code off file once nothing names it. */
    void close(String stockCode) {
        instrumentRepository.findById(stockCode).ifPresent(instrumentRepository::delete);
    }
}
