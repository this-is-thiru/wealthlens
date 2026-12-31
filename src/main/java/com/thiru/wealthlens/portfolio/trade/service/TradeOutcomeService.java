package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.trade.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;

@Service
@Log4j2
@RequiredArgsConstructor
public class TradeOutcomeService {

    private final TradeOutcomeRepository tradeOutcomeRepository;

    public void saveTradeOutcome(TradeOutcomeContext context) {
        TradeOutcomeEntity entity = TJsonMapper.copy(context, TradeOutcomeEntity.class);
        tradeOutcomeRepository.save(entity);
        log.info("Saved trade outcome {}", entity.getId());
    }

    public void saveTradeOutcome(UserMail userMail, TradeOutcomeContext context) {
        TradeOutcomeEntity entity = TJsonMapper.copy(context, TradeOutcomeEntity.class);
        entity.setEmail(userMail.getEmail());
        tradeOutcomeRepository.save(entity);
        log.info("Saved trade outcome {}", entity.getId());
    }

    /**
     * The buy charges by code a lot's earlier disposals already took, summed per code: a later sale takes its share of what is
     * left, as the rupee total does ({@link LotChargeAllocator}), so each code reaches the tax side once in all (W-386a).
     */
    public Map<String, Double> buyChargesTakenFrom(UserMail userMail, String lotId) {
        return buyChargesTakenByLot(userMail.getEmail(), List.of(lotId)).getOrDefault(lotId, Map.of());
    }

    /** {@link #buyChargesTakenFrom} for many lots in one read, by the lot's id; a lot no sale touched is absent (W-961). */
    public Map<String, Map<String, Double>> buyChargesTakenByLot(String email, List<String> lotIds) {
        if (lotIds.isEmpty()) {
            return Map.of();
        }
        Map<String, Map<String, Double>> takenByLot = new HashMap<>();
        tradeOutcomeRepository.findByEmailAndSourceBuyLotIdIn(email, lotIds).forEach(row -> {
            Map<String, Double> taken = takenByLot.computeIfAbsent(row.getSourceBuyLotId(), _ -> new LinkedHashMap<>());
            row.getBuyChargeBreakup().forEach((code, amount) -> taken.merge(code, amount, TMoney::add));
        });
        return takenByLot;
    }

    /** The units earlier sales took from each lot, by the lot's id; a lot no sale touched is absent (W-303b). */
    public Map<String, Double> unitsSoldByLot(String email, List<String> lotIds) {
        if (lotIds.isEmpty()) {
            return Map.of();
        }
        return tradeOutcomeRepository.findByEmailAndSourceBuyLotIdIn(email, lotIds).stream().collect(Collectors.groupingBy(
                TradeOutcomeEntity::getSourceBuyLotId, Collectors.summingDouble(TradeOutcomeEntity::getBuyQuantity)));
    }

    public List<TradeOutcomeEntity> getTradeOutcomesByEmail(String email) {
        return tradeOutcomeRepository.findByEmail(email);
    }

    public List<TradeOutcomeEntity> getTradeOutcomesByEmail(UserMail userMail) {
        return tradeOutcomeRepository.findByEmail(userMail.getEmail());
    }

    public void deleteByEmail(String email) {
        tradeOutcomeRepository.deleteByEmail(email);
        log.info("Deleted all trade outcomes for email: {}", email);
    }

    public void deleteByEmail(UserMail userMail) {
        tradeOutcomeRepository.deleteByEmail(userMail.getEmail());
        log.info("Deleted all trade outcomes for email: {}", userMail.getEmail());
    }
}
