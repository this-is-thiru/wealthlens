package com.thiru.wealthlens.portfolio.instrument.service;

import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentConfirmationRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentResponse;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
            throw new BadRequestException("A stock code is listed twice; nothing was confirmed");
        }
        Map<String, InstrumentEntity> onFile = byCode(stockCodes);
        confirmations.forEach(confirmation -> requireConfirmable(confirmation, onFile.get(confirmation.stockCode())));
        instrumentAliasService.state(confirmations.stream()
                .flatMap(confirmation -> confirmation.identifiers().stream().map(identifier -> identifier.of(confirmation.stockCode())))
                .toList());
        Map<String, InstrumentEntity> instruments = byCode(stockCodes);
        LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
        confirmations.forEach(confirmation -> {
            InstrumentEntity instrument = instruments.get(confirmation.stockCode());
            instrument.setName(confirmation.name());
            instrument.is(confirmation.kind());
            instrument.setCategory(confirmation.category());
            Optional.ofNullable(confirmation.bondFacts()).ifPresent(instrument::setBondFacts);
            Optional.ofNullable(confirmation.maturesOn()).ifPresent(instrument::setMaturesOn);
            instrument.setConfirmedAt(now);
        });
        instrumentRepository.saveAll(instruments.values());
        log.info("Instruments confirmed: {}", confirmations.size());
        Map<String, List<InstrumentAliasEntity>> aliases = instrumentAliasRepository.findByStockCodeIn(stockCodes).stream()
                .collect(Collectors.groupingBy(InstrumentAliasEntity::getStockCode));
        return stockCodes.stream()
                .map(code -> InstrumentResponse.of(instruments.get(code), aliases.getOrDefault(code, List.of()))).toList();
    }

    private Map<String, InstrumentEntity> byCode(List<String> stockCodes) {
        return instrumentRepository.findAllById(stockCodes).stream()
                .collect(Collectors.toMap(InstrumentEntity::getStockCode, Function.identity()));
    }

    private static void requireConfirmable(InstrumentConfirmationRequest confirmation, InstrumentEntity onFile) {
        InstrumentKind kind = confirmation.kind();
        if (confirmation.bondFacts() != null && kind != InstrumentKind.BOND
                || confirmation.maturesOn() != null && kind != InstrumentKind.BOND && kind != InstrumentKind.GOLD_BOND) {
            throw new BadRequestException(confirmation.stockCode() + " is a " + kind + ", which has no bond's facts; nothing was confirmed");
        }
        if (onFile == null) {
            if (confirmation.identifiers().stream().noneMatch(identifier -> identifier.kind() == InstrumentAliasKind.ISIN)) {
                throw new BadRequestException(confirmation.stockCode() + " is not on file, so it needs its ISIN; nothing was confirmed");
            }
            return;
        }
        AssetType assetType = confirmation.kind().assetType();
        if (onFile.getAssetType() != null && onFile.getAssetType() != assetType) {
            throw new BadRequestException(confirmation.stockCode() + "'s trades are recorded as " + onFile.getAssetType() + ", but a "
                    + confirmation.kind() + " is " + assetType + "; correct the trades first. Nothing was confirmed");
        }
    }
}
