package com.thiru.wealthlens.portfolio.service.rebuild;

import com.thiru.wealthlens.portfolio.dto.HoldingRebuildResult;
import com.thiru.wealthlens.portfolio.dto.HoldingRebuildResult.Figures;
import com.thiru.wealthlens.portfolio.dto.HoldingRebuildResult.LotFigure;
import com.thiru.wealthlens.portfolio.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.HoldingRebuildStatus;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.service.ProfitAndLossService;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuildDryRun.FamilyReplay;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.shared.util.math.DoubleUtil;
import com.thiru.wealthlens.shared.util.money.TMoney;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Replaces one holding's stored lots and sale rows by its replay, and the holder's P&amp;L gains of every year they touch by the
 * year's rows, in one transaction (W-540d2a, W-540d Q2 a). Nothing is priced again, so a trade's charges, and the year's charge
 * summary, stay as they were. A holding whose replay the dry run cannot trust is refused, and one holding a trade of the removed V1
 * flow is refused so that history checked by hand is never rewritten (Q-d2a a); the answer then lists what a rebuild would change.
 */
@Service
@Log4j2
@Transactional
@RequiredArgsConstructor
public class HoldingRebuild {

    private final HoldingRebuildDryRun dryRun;
    private final PortfolioRepository portfolioRepository;
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final ProfitAndLossService profitAndLossService;

    public HoldingRebuildResult rebuild(UserMail userMail, HoldingKey key) {
        String email = userMail.getEmail();
        FamilyReplay family = dryRun.familyOf(email, key).orElseThrow(() -> new IllegalArgumentException("The user holds no entry, lot"
                + " or sale row of " + key.stockCode() + " at " + key.brokerName() + " for that account holder"));
        Figures stored = figures(family.storedLots(), family.storedRows());
        if (family.notReplayed().isPresent()) {
            return refused(HoldingRebuildStatus.REFUSED_NOT_REPLAYED, family.notReplayed().get(), family, stored);
        }
        if (family.hasV1OrFlowlessTrade()) {
            return refused(HoldingRebuildStatus.REFUSED_V1_FLOW, "the holding holds a trade of the removed V1 flow, or one recorded"
                    + " before trades named their flow; its history is kept as stored", family, stored);
        }
        if (!family.replayed().refusedSales().isEmpty()) {
            return refused(HoldingRebuildStatus.REFUSED_NOT_REPLAYED, "the replay cannot take a sale: "
                    + family.replayed().refusedSales(), family, stored);
        }
        if (family.differences().isEmpty()) {
            return new HoldingRebuildResult(HoldingRebuildStatus.UNCHANGED, null, family.differences(), stored, stored);
        }
        write(email, key.accountHolderId(), family);
        List<TradeOutcomeEntity> rows = tradeOutcomeRepository.findByEmail(email).stream()
                .filter(row -> HoldingKey.of(row).accountHolderId().equals(key.accountHolderId()))
                .filter(row -> family.family().contains(HoldingKey.of(row))).toList();
        Figures after = figures(portfolioRepository.findByEmail(email).stream().filter(lot -> family.family().contains(HoldingKey.of(lot)))
                .toList(), rows);
        log.info("Rebuilt holding {} at {}: {} differences replaced", key.stockCode(), key.brokerName(), family.differences().size());
        return new HoldingRebuildResult(HoldingRebuildStatus.REBUILT, null, family.differences(), stored, after);
    }

    private void write(String email, String holderId, FamilyReplay family) {
        List<AssetEntity> lots = family.replayed().lots().stream().filter(lot -> !DoubleUtil.equal(0, lot.getQuantity())).toList();
        List<TradeOutcomeEntity> rows = family.replayed().rowsBySale().values().stream().flatMap(List::stream)
                .map(context -> outcomeOf(email, context))
                .sorted(Comparator.comparing(TradeOutcomeEntity::getSellDate).thenComparing(TradeOutcomeEntity::getSourceSellTransactionId)
                        .thenComparing(TradeOutcomeEntity::getSourceBuyLotId)).toList();
        Set<String> years = new TreeSet<>();
        family.storedRows().forEach(row -> years.add(yearOf(row.getSellDate())));
        rows.forEach(row -> years.add(yearOf(row.getSellDate())));

        tradeOutcomeRepository.deleteAll(family.storedRows());
        portfolioRepository.deleteAll(family.storedLots());
        portfolioRepository.flush();
        portfolioRepository.saveAll(lots);
        tradeOutcomeRepository.saveAll(rows);
        portfolioRepository.flush();

        List<TradeOutcomeEntity> holderRows = tradeOutcomeRepository.findByEmail(email).stream()
                .filter(row -> row.getAssetType() != AssetType.LAND_OR_BUILDING)
                .filter(row -> holderId.equals(row.getAccountHolderId())).toList();
        for (String year : years) {
            profitAndLossService.recomputeGains(email, holderId, year,
                    holderRows.stream().filter(row -> year.equals(yearOf(row.getSellDate()))).toList());
        }
    }

    private static TradeOutcomeEntity outcomeOf(String email, TradeOutcomeContext context) {
        TradeOutcomeEntity entity = TJsonMapper.copy(context, TradeOutcomeEntity.class);
        entity.setEmail(email);
        return entity;
    }

    private static HoldingRebuildResult refused(HoldingRebuildStatus status, String reason, FamilyReplay family, Figures stored) {
        return new HoldingRebuildResult(status, reason, family.differences(), stored, stored);
    }

    private static Figures figures(List<AssetEntity> lots, List<TradeOutcomeEntity> rows) {
        List<LotFigure> open = lots.stream().filter(lot -> !DoubleUtil.equal(0, lot.getQuantity()))
                .sorted(Comparator.comparing(AssetEntity::getTransactionDate).thenComparing(AssetEntity::getId))
                .map(lot -> new LotFigure(lot.getStockCode(), lot.getBrokerName(), lot.getQuantity(), lot.getPrice())).toList();
        Map<String, Double> gains = new TreeMap<>();
        rows.forEach(row -> gains.merge(yearOf(row.getSellDate()), row.getNetProfit(), TMoney::add));
        return new Figures(open, gains);
    }

    private static String yearOf(LocalDate sellDate) {
        return FinancialYear.containing(sellDate).label();
    }
}
