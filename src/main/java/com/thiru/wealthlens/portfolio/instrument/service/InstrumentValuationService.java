package com.thiru.wealthlens.portfolio.instrument.service;

import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.instrument.dto.StockFactRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.StockFactRefusal.Reason;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.entity.InstrumentValuationEntity;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentValuationRepository;
import com.thiru.wealthlens.portfolio.trade.config.TradeExchangeProperties;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Registers dated instrument facts and retrieves the observations for a set of sold instruments. */
@Service
@Transactional
@RequiredArgsConstructor
public class InstrumentValuationService {

    private static final Sort BY_STOCK_AND_DAY = Sort.by("stockCode", "valuedOn", "exchange");

    private final InstrumentValuationRepository repository;
    private final TradeExchangeProperties tradeExchangeProperties;
    private final InstrumentService instrumentService;

    /** Registers the complete list atomically, leaving an identical observation on file. */
    public Registration register(List<InstrumentValuation> valuations) {
        List<String> equityExchanges = tradeExchangeProperties.acceptedFor(AssetType.EQUITY);
        Set<Key> seen = new HashSet<>();
        List<InstrumentValuation> created = new ArrayList<>();
        List<InstrumentValuation> skipped = new ArrayList<>();
        for (InstrumentValuation valuation : valuations) {
            if (valuation.exchange().isPresent() && !equityExchanges.contains(valuation.exchange().get())) {
                throw StockFactRefusal.ofValue(Reason.EXCHANGE_NOT_ACCEPTED, valuation, "Exchange " + valuation.exchange().get()
                        + " is not an accepted equity exchange (" + String.join(", ", equityExchanges) + ")");
            }
            Key key = new Key(valuation.stockCode(), valuation.valuedOn(), valuation.exchange());
            if (!seen.add(key)) {
                throw StockFactRefusal.ofValue(Reason.LISTED_TWICE, valuation, "The valuation of " + describe(key) + " is listed twice");
            }
            Optional<InstrumentValuationEntity> stored =
                    repository.findObservation(key.stockCode(), key.date(), key.exchange().orElse(null));
            if (stored.isEmpty()) {
                created.add(valuation);
            } else if (sameValue(stored.get(), valuation)) {
                skipped.add(valuation);
            } else {
                throw StockFactRefusal.ofValue(Reason.ANOTHER_ON_FILE, valuation, "A different valuation of " + describe(key) + " is on file");
            }
        }
        instrumentService.requireOnFile(created.stream().map(InstrumentValuation::stockCode).collect(Collectors.toSet()));
        repository.saveAll(created.stream().map(InstrumentValuationService::entityOf).toList());
        return new Registration(created, skipped);
    }

    /** Every valuation on file, by stock code, then day, then exchange (W-705). */
    @Transactional(readOnly = true)
    public Page<InstrumentValuation> valuations(Pageable pageable) {
        return repository.findAll(PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), BY_STOCK_AND_DAY))
                .map(InstrumentValuationEntity::valuation);
    }

    @Transactional(readOnly = true)
    public Map<String, List<InstrumentValuation>> forStocks(Set<String> stocks) {
        return stocks.isEmpty() ? Map.of() : repository.findByStockCodeInOrderByStockCodeAscValuedOnAsc(stocks).stream()
                .map(InstrumentValuationEntity::valuation).collect(Collectors.groupingBy(InstrumentValuation::stockCode));
    }

    private static String describe(Key key) {
        return key.stockCode() + " on " + key.date() + key.exchange().map(ex -> " (" + ex + ")").orElse("");
    }

    private static InstrumentValuationEntity entityOf(InstrumentValuation value) {
        InstrumentValuationEntity row = new InstrumentValuationEntity();
        row.setStockCode(value.stockCode());
        row.setValuedOn(value.valuedOn());
        row.setValuePerUnitRupees(value.valuePerUnitRupees());
        row.setBasis(value.basis());
        row.setExchange(value.exchange().orElse(null));
        row.setQuotedOn(value.quotedOn().orElse(null));
        return row;
    }

    static boolean sameValue(InstrumentValuationEntity stored, InstrumentValuation valuation) {
        BigDecimal amount = valuation.valuePerUnitRupees();
        return stored.getBasis() == valuation.basis()
                && (amount == null || amount.compareTo(stored.getValuePerUnitRupees()) == 0)
                && Objects.equals(stored.getQuotedOn(), valuation.quotedOn().orElse(null));
    }

    private record Key(String stockCode, LocalDate date, Optional<String> exchange) {
    }

    public record Registration(List<InstrumentValuation> created, List<InstrumentValuation> skipped) {
        public Registration {
            created = List.copyOf(created);
            skipped = List.copyOf(skipped);
        }
    }
}
