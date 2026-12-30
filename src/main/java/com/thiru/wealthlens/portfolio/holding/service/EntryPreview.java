package com.thiru.wealthlens.portfolio.holding.service;

import com.thiru.wealthlens.portfolio.holding.dto.EntryEffect;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentLabel;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import com.thiru.wealthlens.shared.util.money.TMoney;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What recording or removing a movement or a custody transfer would do (W-731): the change itself, run in a transaction that is
 * always rolled back, with the holdings read before and after it. One that would be refused is refused here in the same words.
 */
@Service
@Log4j2
@RequiredArgsConstructor
public class EntryPreview {

    private final PortfolioRepository portfolioRepository;
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final InstrumentService instrumentService;
    private final AccountHolders accountHolders;
    private final PlatformTransactionManager transactionManager;

    private record Stored(Map<HoldingKey, Double> held, Map<String, Double> gains) {
    }

    public EntryEffect effectOf(UserMail userMail, Consumer<UserMail> change) {
        EntryEffect effect = new TransactionTemplate(transactionManager).execute(status -> {
            status.setRollbackOnly();
            Stored before = storedOf(userMail.getEmail());
            change.accept(userMail);
            return differences(before, storedOf(userMail.getEmail()));
        });
        log.info("The change to a holding was a preview; nothing of it was kept");
        return effect;
    }

    private Stored storedOf(String email) {
        Map<HoldingKey, Double> held = portfolioRepository.findByEmail(email).stream().collect(Collectors.groupingBy(
                EntryPreview::keyOf, () -> new TreeMap<>(HoldingKey.READING_ORDER), Collectors.summingDouble(AssetEntity::getQuantity)));
        Map<String, Double> gains = new TreeMap<>();
        tradeOutcomeRepository.findByEmail(email).forEach(row -> gains.merge(FinancialYear.containing(row.getSellDate()).label(),
                row.getNetProfit(), TMoney::add));
        return new Stored(held, gains);
    }

    private static HoldingKey keyOf(AssetEntity lot) {
        return new HoldingKey(lot.getEmail(), lot.getStockCode(), lot.getBrokerName(), lot.getAccountHolderId());
    }

    private EntryEffect differences(Stored before, Stored after) {
        TreeSet<HoldingKey> keys = new TreeSet<>(HoldingKey.READING_ORDER);
        keys.addAll(before.held().keySet());
        keys.addAll(after.held().keySet());
        List<HoldingKey> changed = keys.stream()
                .filter(key -> !DoubleUtil.equal(before.held().getOrDefault(key, 0.0), after.held().getOrDefault(key, 0.0))).toList();
        Map<String, InstrumentLabel> labels = instrumentService.labelsOf(changed.stream().map(HoldingKey::stockCode).collect(Collectors.toSet()));
        Map<String, String> holders = accountHolders.names(changed.stream().map(HoldingKey::accountHolderId).collect(Collectors.toSet()));
        List<EntryEffect.HeldQuantity> holdings = changed.stream().map(key -> {
            Optional<InstrumentLabel> label = Optional.ofNullable(labels.get(key.stockCode()));
            return new EntryEffect.HeldQuantity(key.stockCode(), key.brokerName(), key.accountHolderId(), before.held().getOrDefault(key, 0.0),
                    after.held().getOrDefault(key, 0.0), label.map(InstrumentLabel::name).orElse(null),
                    label.map(InstrumentLabel::kind).orElse(null), holders.get(key.accountHolderId()));
        }).toList();
        TreeSet<String> years = new TreeSet<>(before.gains().keySet());
        years.addAll(after.gains().keySet());
        return new EntryEffect(holdings, years.stream()
                .map(year -> new EntryEffect.YearGain(year, before.gains().getOrDefault(year, 0.0), after.gains().getOrDefault(year, 0.0)))
                .filter(year -> !DoubleUtil.equal(year.realisedGainBefore(), year.realisedGainAfter())).toList());
    }
}
