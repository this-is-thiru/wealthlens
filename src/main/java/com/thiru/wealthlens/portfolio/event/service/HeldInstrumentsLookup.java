package com.thiru.wealthlens.portfolio.event.service;

import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Every stock code and ISIN any user has ever traded, held or moved, for the held-only upload filter (W-540q2). */
@Component
@RequiredArgsConstructor
public class HeldInstrumentsLookup {

    private final PortfolioRepository portfolioRepository;
    private final TransactionRepository transactionRepository;
    private final SecurityMovementRepository securityMovementRepository;

    @Transactional(readOnly = true)
    public HeldInstruments held() {
        Set<String> stockCodes = new HashSet<>();
        stockCodes.addAll(portfolioRepository.findDistinctStockCodes());
        stockCodes.addAll(transactionRepository.findDistinctStockCodes());
        stockCodes.addAll(securityMovementRepository.findDistinctStockCodes());
        Set<String> isins = new HashSet<>();
        isins.addAll(portfolioRepository.findDistinctIsins());
        isins.addAll(transactionRepository.findDistinctIsins());
        isins.addAll(securityMovementRepository.findDistinctIsins());
        return new HeldInstruments(clean(stockCodes), clean(isins));
    }

    private static Set<String> clean(Set<String> values) {
        return values.stream().filter(Objects::nonNull).filter(value -> !value.isBlank())
                .collect(Collectors.toUnmodifiableSet());
    }

    /** The distinct held values; a row matches when either its stock code or its ISIN is held. */
    public record HeldInstruments(Set<String> stockCodes, Set<String> isins) {

        public boolean holds(String stockCode, String isin) {
            return stockCode != null && stockCodes.contains(stockCode) || isin != null && isins.contains(isin);
        }
    }
}
