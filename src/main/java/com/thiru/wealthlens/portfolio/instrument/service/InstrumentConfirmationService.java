package com.thiru.wealthlens.portfolio.instrument.service;

import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentConfirmationRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentEntryRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentEntryRefusal.Reason;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentResponse;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentEntity;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentAliasRepository;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The owner says what instruments are, and enters new ones (W-650c, D-1631): the only way a kind is set after V75's fill. */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class InstrumentConfirmationService {

    private final InstrumentRepository instrumentRepository;
    private final InstrumentAliasRepository instrumentAliasRepository;
    private final InstrumentAliasService instrumentAliasService;
    private final Clock clock;

    /**
     * Confirms every instrument sent, or none.
     *
     * @throws BadRequestException where a code is listed twice, a new code brings no ISIN, a bond's facts are given for another kind, or
     *         its trades are of another asset type
     */
    public List<InstrumentResponse> confirm(List<InstrumentConfirmationRequest> confirmations) {
        List<String> stockCodes = confirmations.stream().map(InstrumentConfirmationRequest::stockCode).distinct().toList();
        if (stockCodes.size() < confirmations.size()) {
            throw InstrumentEntryRefusal.ofStocks(Reason.STOCK_LISTED_TWICE, repeated(confirmations), "A stock code is listed twice; nothing was confirmed");
        }
        Map<String, InstrumentEntity> instruments = byCode(stockCodes);
        confirmations.forEach(confirmation -> requireConfirmable(confirmation, instruments.get(confirmation.stockCode())));
        LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
        confirmations.forEach(confirmation -> {
            InstrumentEntity instrument = instruments.computeIfAbsent(confirmation.stockCode(), InstrumentEntity::of);
            instrument.setName(confirmation.name());
            instrument.is(confirmation.kind());
            instrument.setCategory(confirmation.category());
            instrument.setFundUnderlying(confirmation.underlying());
            Optional.ofNullable(confirmation.bondFacts()).ifPresent(instrument::setBondFacts);
            Optional.ofNullable(confirmation.maturesOn()).ifPresent(instrument::setMaturesOn);
            instrument.setConfirmedAt(now);
        });
        // Written at once: the identifiers saved next reference these rows
        instrumentRepository.saveAllAndFlush(instruments.values());
        instrumentAliasService.state(confirmations.stream()
                .flatMap(confirmation -> confirmation.identifiers().stream().map(identifier -> identifier.of(confirmation.stockCode())))
                .toList());
        log.info("Instruments confirmed: {}", confirmations.size());
        Map<String, List<InstrumentAliasEntity>> aliases = instrumentAliasRepository.findByStockCodeIn(stockCodes).stream()
                .collect(Collectors.groupingBy(InstrumentAliasEntity::getStockCode));
        return stockCodes.stream()
                .map(code -> InstrumentResponse.of(instruments.get(code), aliases.getOrDefault(code, List.of()))).toList();
    }

    private static List<String> repeated(List<InstrumentConfirmationRequest> confirmations) {
        Set<String> seen = new HashSet<>();
        return confirmations.stream().map(InstrumentConfirmationRequest::stockCode).filter(stockCode -> !seen.add(stockCode)).distinct().toList();
    }

    private Map<String, InstrumentEntity> byCode(List<String> stockCodes) {
        return instrumentRepository.findAllById(stockCodes).stream()
                .collect(Collectors.toMap(InstrumentEntity::getStockCode, Function.identity()));
    }

    private static void requireConfirmable(InstrumentConfirmationRequest confirmation, InstrumentEntity onFile) {
        InstrumentKind kind = confirmation.kind();
        if (confirmation.bondFacts() != null && kind != InstrumentKind.BOND
                || confirmation.maturesOn() != null && kind != InstrumentKind.BOND && kind != InstrumentKind.GOLD_BOND) {
            throw InstrumentEntryRefusal.ofStocks(Reason.BOND_FACTS_NOT_EXPECTED, List.of(confirmation.stockCode()),
                    confirmation.stockCode() + " is a " + kind + ", which has no bond's facts; nothing was confirmed");
        }
        if (onFile == null && confirmation.identifiers().stream().noneMatch(identifier -> identifier.kind() == InstrumentAliasKind.ISIN)) {
            throw InstrumentEntryRefusal.ofStocks(Reason.ISIN_NEEDED, List.of(confirmation.stockCode()),
                    confirmation.stockCode() + " is not on file, so it needs its ISIN; nothing was confirmed");
        }
        if (onFile != null && onFile.getAssetType() != kind.assetType()) {
            throw InstrumentEntryRefusal.assetTypeDiffers(confirmation.stockCode(), onFile.getAssetType(),
                    confirmation.stockCode() + "'s trades are recorded as " + onFile.getAssetType() + ", but a "
                    + kind + " is " + kind.assetType() + "; correct the trades first. Nothing was confirmed");
        }
        requireUnderlyingAsKindSays(confirmation);
    }

    private static void requireUnderlyingAsKindSays(InstrumentConfirmationRequest confirmation) {
        InstrumentKind kind = confirmation.kind();
        if (kind.underlying().isPresent() == (confirmation.underlying() != null)) {
            throw InstrumentEntryRefusal.ofStocks(kind.underlying().isPresent() ? Reason.UNDERLYING_NOT_EXPECTED : Reason.UNDERLYING_NEEDED,
                    List.of(confirmation.stockCode()), confirmation.stockCode() + " is a " + kind + (kind.underlying().isPresent()
                    ? ", whose kind says what it holds; leave underlying out" : ", so say what it holds as underlying") + ". Nothing was confirmed");
        }
    }
}
