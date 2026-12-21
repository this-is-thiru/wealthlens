package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.dto.InstrumentValuation.Basis;
import com.thiru.wealthlens.portfolio.entity.InstrumentValuationEntity;
import com.thiru.wealthlens.portfolio.repository.InstrumentValuationRepository;
import com.thiru.wealthlens.portfolio.service.InstrumentValuationService.Registration;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Seeds the shipped 31-Jan-2018 exchange valuations into {@code portfolio.instrument_valuations} (W-590, D-1513).
 * Maps each ISIN through the instrument registry's ISIN days covering {@code valuedOn}, leaves any stock code that
 * already has a hand-entered row on that date untouched, and registers the remaining quotes in one atomic call.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class InstrumentValuationSeedService {

    private static final String RESOURCE = "data/portfolio/valuations-2018-01-31.json";

    private final InstrumentAliasService instrumentAliasService;
    private final InstrumentValuationRepository instrumentValuationRepository;
    private final InstrumentValuationService instrumentValuationService;
    private final JsonMapper jsonMapper;

    /** Reads the shipped 2018-01-31 file and registers every quote whose ISIN is registered for that date. */
    public SeedReport seed() {
        SeedFile file = readSeedFile();
        LocalDate valuedOn = file.valuedOn();
        Set<String> handEnteredOnFile = instrumentValuationRepository.findByValuedOnAndExchangeIsNull(valuedOn).stream()
                .map(InstrumentValuationEntity::getStockCode)
                .collect(Collectors.toSet());

        Map<String, Optional<String>> stockByIsin = new HashMap<>();
        Set<String> unregisteredIsins = new HashSet<>();
        Set<String> handEnteredLeft = new TreeSet<>();
        List<InstrumentValuation> toRegister = new ArrayList<>();

        for (SeedQuote quote : file.quotes()) {
            Optional<String> stockCode = stockByIsin.computeIfAbsent(
                    quote.isin(), isin -> instrumentAliasService.stockCodeOfIsinOn(isin, valuedOn));
            if (stockCode.isEmpty()) {
                unregisteredIsins.add(quote.isin());
                continue;
            }
            String code = stockCode.get();
            if (handEnteredOnFile.contains(code)) {
                handEnteredLeft.add(code);
                continue;
            }
            toRegister.add(new InstrumentValuation(code, valuedOn, new BigDecimal(quote.high()), Basis.QUOTED_HIGH,
                    Optional.of(quote.exchange()), Optional.of(quote.quotedOn())));
        }

        Registration registration = instrumentValuationService.register(toRegister);
        log.info("Instrument valuation seed ({}): {} created, {} skipped, {} hand-entered left, {} unregistered ISINs",
                valuedOn, registration.created().size(), registration.skipped().size(),
                handEnteredLeft.size(), unregisteredIsins.size());
        return new SeedReport(registration.created().size(), registration.skipped().size(),
                List.copyOf(handEnteredLeft), unregisteredIsins.size());
    }

    private SeedFile readSeedFile() {
        ClassPathResource resource = new ClassPathResource(RESOURCE);
        try (InputStream stream = resource.getInputStream()) {
            return jsonMapper.readValue(stream, SeedFile.class);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read shipped valuation seed " + RESOURCE, e);
        }
    }

    private record SeedFile(LocalDate valuedOn, List<SeedSource> sources, List<SeedQuote> quotes) {
    }

    private record SeedSource(String url, String sha256) {
    }

    private record SeedQuote(String isin, String exchange, String symbol, String high, LocalDate quotedOn) {
    }

    public record SeedReport(int created, int skipped, List<String> handEntered, int unregistered) {
        public SeedReport {
            handEntered = List.copyOf(handEntered);
        }
    }
}
