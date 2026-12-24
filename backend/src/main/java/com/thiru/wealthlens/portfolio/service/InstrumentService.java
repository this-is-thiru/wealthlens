package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.InstrumentConfirmationRequest;
import com.thiru.wealthlens.portfolio.dto.InstrumentResponse;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.entity.InstrumentAliasEntity;
import com.thiru.wealthlens.portfolio.entity.InstrumentEntity;
import com.thiru.wealthlens.portfolio.repository.InstrumentAliasRepository;
import com.thiru.wealthlens.portfolio.repository.InstrumentRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The instruments themselves (W-650, D-1631): the one place that says what a stock code is. A code enters when an identifier of it is
 * registered, not yet confirmed; the owner then confirms its name and kind, since every account reads the same row.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class InstrumentService {

    private final InstrumentRepository instrumentRepository;
    private final InstrumentAliasRepository instrumentAliasRepository;
    private final Clock clock;

    /** Adds each code not on file, with nothing known of it but the code. */
    public void addMissing(Collection<String> stockCodes) {
        Set<String> onFile = instrumentRepository.findAllById(stockCodes).stream().map(InstrumentEntity::getStockCode)
                .collect(Collectors.toSet());
        List<InstrumentEntity> missing = stockCodes.stream().distinct().filter(code -> !onFile.contains(code))
                .map(code -> new InstrumentEntity(code, null, null, null, null, null)).toList();
        // Written at once: the identifiers saved next reference these rows
        instrumentRepository.saveAllAndFlush(missing);
    }

    /**
     * Confirms what the instrument is.
     *
     * @throws BadRequestException where the code is not on file, or its trades are kept under another asset type than the kind's
     */
    public InstrumentResponse confirm(String stockCode, InstrumentConfirmationRequest confirmation) {
        InstrumentEntity instrument = instrumentRepository.findById(stockCode).orElseThrow(() -> new BadRequestException(stockCode
                + " is not an instrument on file; register an identifier of it at POST /api/v1/admin/portfolio/instrument-aliases"));
        AssetType assetType = confirmation.kind().assetType();
        if (instrument.getAssetType() != null && instrument.getAssetType() != assetType) {
            throw new BadRequestException(stockCode + "'s trades are recorded as " + instrument.getAssetType() + ", but a "
                    + confirmation.kind() + " is " + assetType + "; correct the trades first");
        }
        instrument.setName(confirmation.name());
        instrument.setAssetType(assetType);
        instrument.setKind(confirmation.kind());
        instrument.setConfirmedAt(LocalDateTime.now(clock.withZone(ZoneOffset.UTC)));
        instrumentRepository.save(instrument);
        log.info("Instrument {} confirmed as {}", stockCode, confirmation.kind());
        return InstrumentResponse.of(instrument, instrumentAliasRepository.findByStockCodeIn(List.of(stockCode)));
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

    /** Puts the new code on file under its new name, with all that is known of the old, before the old code's rows move to it. */
    void openFor(String stockCode, String toStockCode, String toStockName) {
        Optional<InstrumentEntity> kept = instrumentRepository.findById(toStockCode).or(() -> instrumentRepository.findById(stockCode)
                .map(old -> new InstrumentEntity(toStockCode, null, old.getAssetType(), old.getKind(), old.getConfirmedAt(), null)));
        kept.ifPresent(instrument -> {
            instrument.setName(toStockName);
            instrumentRepository.saveAndFlush(instrument);
        });
    }

    /** Takes the old code off file once nothing names it. */
    void close(String stockCode) {
        instrumentRepository.findById(stockCode).ifPresent(instrumentRepository::delete);
    }
}
