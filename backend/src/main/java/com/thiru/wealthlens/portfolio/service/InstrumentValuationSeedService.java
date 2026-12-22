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
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Seeds the shipped 31-Jan-2018 exchange highs (W-590, D-1513) and the NAVs of fund units not listed then (W-608,
 * D-1518) into {@code portfolio.instrument_valuations}.
 * Maps each ISIN through the instrument registry's ISIN days covering {@code valuedOn}, leaves any stock code that
 * already has a hand-entered row on that date untouched, and registers the remaining values in one atomic call.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class InstrumentValuationSeedService {

    private static final String QUOTES = "data/portfolio/valuations-2018-01-31.json";
    private static final String NAVS = "data/portfolio/nav-2018-01-31.json";

    private final InstrumentAliasService instrumentAliasService;
    private final InstrumentValuationRepository instrumentValuationRepository;
    private final InstrumentValuationService instrumentValuationService;
    private final JsonMapper jsonMapper;

    /** Reads the shipped 2018-01-31 files and registers every value whose ISIN is registered for that date. */
    public SeedReport seed() {
        QuoteFile quoteFile = read(QUOTES, QuoteFile.class);
        NavFile navFile = read(NAVS, NavFile.class);
        LocalDate valuedOn = quoteFile.valuedOn();
        Map<String, InstrumentValuationEntity> withoutExchange = instrumentValuationRepository
                .findByValuedOnAndExchangeIsNull(valuedOn).stream()
                .collect(Collectors.toMap(InstrumentValuationEntity::getStockCode, Function.identity()));

        Map<String, Optional<String>> stockByIsin = new HashMap<>();
        Set<String> unregisteredIsins = new HashSet<>();
        Set<String> handEnteredLeft = new TreeSet<>();
        List<InstrumentValuation> toRegister = new ArrayList<>();
        for (ShippedValue shipped : shippedValues(quoteFile, navFile)) {
            Optional<String> stockCode = stockByIsin.computeIfAbsent(
                    shipped.isin(), isin -> instrumentAliasService.stockCodeOfIsinOn(isin, valuedOn));
            if (stockCode.isEmpty()) {
                unregisteredIsins.add(shipped.isin());
                continue;
            }
            InstrumentValuation valuation = shipped.valuationOf(stockCode.get(), valuedOn);
            if (isHandEntered(withoutExchange.get(stockCode.get()), valuation)) {
                handEnteredLeft.add(stockCode.get());
                continue;
            }
            toRegister.add(valuation);
        }

        Registration registration = instrumentValuationService.register(toRegister);
        log.info("Instrument valuation seed ({}): {} created, {} skipped, {} hand-entered left, {} unregistered ISINs",
                valuedOn, registration.created().size(), registration.skipped().size(),
                handEnteredLeft.size(), unregisteredIsins.size());
        return new SeedReport(registration.created().size(), registration.skipped().size(),
                List.copyOf(handEnteredLeft), unregisteredIsins.size());
    }

    /** A seeded NAV has no exchange either, so a row on file is the owner's unless it is the very NAV being seeded. */
    private static boolean isHandEntered(InstrumentValuationEntity withoutExchange, InstrumentValuation shipped) {
        return withoutExchange != null
                && (shipped.exchange().isPresent() || !InstrumentValuationService.sameValue(withoutExchange, shipped));
    }

    private static List<ShippedValue> shippedValues(QuoteFile quoteFile, NavFile navFile) {
        Stream<ShippedValue> quotes = quoteFile.quotes().stream().map(quote -> new ShippedValue(quote.isin(),
                new BigDecimal(quote.high()), Basis.QUOTED_HIGH, Optional.of(quote.exchange()), quote.quotedOn()));
        Stream<ShippedValue> navs = navFile.navs().stream().map(nav -> new ShippedValue(nav.isin(),
                new BigDecimal(nav.nav()), Basis.NAV, Optional.empty(), navFile.valuedOn()));
        return Stream.concat(quotes, navs).toList();
    }

    private <T> T read(String resource, Class<T> type) {
        try (InputStream stream = new ClassPathResource(resource).getInputStream()) {
            return jsonMapper.readValue(stream, type);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read shipped valuation seed " + resource, e);
        }
    }

    private record ShippedValue(String isin, BigDecimal valuePerUnitRupees, Basis basis, Optional<String> exchange,
                                LocalDate quotedOn) {

        InstrumentValuation valuationOf(String stockCode, LocalDate valuedOn) {
            return new InstrumentValuation(stockCode, valuedOn, valuePerUnitRupees, basis, exchange, Optional.of(quotedOn));
        }
    }

    private record QuoteFile(LocalDate valuedOn, List<SeedSource> sources, List<SeedQuote> quotes) {
    }

    private record NavFile(LocalDate valuedOn, SeedSource source, List<SeedNav> navs) {
    }

    private record SeedSource(String url, String sha256) {
    }

    private record SeedQuote(String isin, String exchange, String symbol, String high, LocalDate quotedOn) {
    }

    private record SeedNav(String isin, String schemeCode, String nav) {
    }

    public record SeedReport(int created, int skipped, List<String> handEntered, int unregistered) {
        public SeedReport {
            handEntered = List.copyOf(handEntered);
        }
    }
}
