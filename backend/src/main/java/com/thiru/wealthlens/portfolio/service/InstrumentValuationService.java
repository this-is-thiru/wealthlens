package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.portfolio.dto.InstrumentValuation;
import com.thiru.wealthlens.portfolio.entity.InstrumentValuationEntity;
import com.thiru.wealthlens.portfolio.repository.InstrumentValuationRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Registers dated instrument facts and retrieves the observations for a set of sold instruments. */
@Service
@Transactional
@RequiredArgsConstructor
public class InstrumentValuationService {

    private final InstrumentValuationRepository repository;

    /** Registers the complete list atomically, leaving an identical observation on file. */
    public Registration register(List<InstrumentValuation> valuations) {
        Set<Key> seen = new HashSet<>();
        List<InstrumentValuation> created = new ArrayList<>();
        List<InstrumentValuation> skipped = new ArrayList<>();
        for (InstrumentValuation valuation : valuations) {
            Key key = new Key(valuation.stockCode(), valuation.valuedOn());
            if (!seen.add(key)) {
                throw new BadRequestException("The valuation of " + valuation.stockCode() + " on " + valuation.valuedOn()
                        + " is listed twice");
            }
            Optional<InstrumentValuationEntity> stored = repository.findByStockCodeAndValuedOn(key.stockCode(), key.date());
            if (stored.isEmpty()) {
                created.add(valuation);
            } else if (sameValue(stored.get(), valuation)) {
                skipped.add(valuation);
            } else {
                throw new BadRequestException("A different valuation of " + key.stockCode() + " on " + key.date() + " is on file");
            }
        }
        repository.saveAll(created.stream().map(InstrumentValuationService::entityOf).toList());
        return new Registration(created, skipped);
    }

    @Transactional(readOnly = true)
    public Map<String, List<InstrumentValuation>> forStocks(Set<String> stocks) {
        return stocks.isEmpty() ? Map.of() : repository.findByStockCodeInOrderByStockCodeAscValuedOnAsc(stocks).stream()
                .map(InstrumentValuationEntity::valuation).collect(Collectors.groupingBy(InstrumentValuation::stockCode));
    }

    private static InstrumentValuationEntity entityOf(InstrumentValuation value) {
        InstrumentValuationEntity row = new InstrumentValuationEntity();
        row.setStockCode(value.stockCode());
        row.setValuedOn(value.valuedOn());
        row.setValuePerUnitRupees(value.valuePerUnitRupees());
        row.setBasis(value.basis());
        return row;
    }

    private static boolean sameValue(InstrumentValuationEntity stored, InstrumentValuation valuation) {
        BigDecimal amount = valuation.valuePerUnitRupees();
        return stored.getBasis() == valuation.basis() && (amount == null || amount.compareTo(stored.getValuePerUnitRupees()) == 0);
    }

    private record Key(String stockCode, LocalDate date) {
    }

    public record Registration(List<InstrumentValuation> created, List<InstrumentValuation> skipped) {
        public Registration {
            created = List.copyOf(created);
            skipped = List.copyOf(skipped);
        }
    }
}
