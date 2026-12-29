package com.thiru.wealthlens.portfolio.event.service;

import com.thiru.wealthlens.portfolio.event.dto.CorporateActionLegDto;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionRefusal;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionRefusalReason;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;

/** What a correction of a recorded action may change (W-655). */
@UtilityClass
class CorporateActionCorrection {

    private static final Map<String, Function<CorporateActionEntity, Object>> FACTS_HOLDINGS_REST_ON = factsHoldingsRestOn();

    private static Map<String, Function<CorporateActionEntity, Object>> factsHoldingsRestOn() {
        Map<String, Function<CorporateActionEntity, Object>> facts = new LinkedHashMap<>();
        facts.put("toStockCode", CorporateActionEntity::getToStockCode);
        facts.put("toStockName", CorporateActionEntity::getToStockName);
        facts.put("toIsin", CorporateActionEntity::getToIsin);
        facts.put("assetType", CorporateActionEntity::getAssetType);
        facts.put("recordDate", CorporateActionEntity::getRecordDate);
        facts.put("exDate", CorporateActionEntity::getExDate);
        facts.put("allotmentDate", CorporateActionEntity::getAllotmentDate);
        facts.put("windowOpens", CorporateActionEntity::getWindowOpens);
        facts.put("windowCloses", CorporateActionEntity::getWindowCloses);
        facts.put("windowSettles", CorporateActionEntity::getWindowSettles);
        facts.put("priority", CorporateActionEntity::getPriority);
        facts.put("actionPrice", CorporateActionEntity::getActionPrice);
        facts.put("ratio", CorporateActionEntity::getRatio);
        facts.put("demergerDetail", action -> TJsonMapper.writeValueAsString(action.getDemergerDetail()));
        return facts;
    }

    static void refuseAnotherEvent(CorporateActionEntity recorded, CorporateActionEntity corrected) {
        if (!Objects.equals(recorded.getStockCode(), corrected.getStockCode()) || recorded.getType() != corrected.getType()) {
            throw CorporateActionRefusal.of(CorporateActionRefusalReason.ANOTHER_STOCK_OR_TYPE, "Corporate action " + recorded.getId() + " is a " + recorded.getType() + " on "
                    + recorded.getStockCode() + "; a correction keeps its stock and type, so delete it and record the other one");
        }
    }

    static void refuseChangeOfUsedFacts(CorporateActionEntity recorded, List<CorporateActionLegEntity> recordedLegs,
                                        CorporateActionEntity corrected, List<CorporateActionLegEntity> correctedLegs) {
        List<String> changed = new ArrayList<>();
        FACTS_HOLDINGS_REST_ON.forEach((name, fact) -> {
            if (!Objects.equals(fact.apply(recorded), fact.apply(corrected))) {
                changed.add(name);
            }
        });
        if (!termsOf(recordedLegs).equals(termsOf(correctedLegs))) {
            changed.add("legs");
        }
        if (!changed.isEmpty()) {
            throw CorporateActionRefusal.ofUsedFields(changed, "The " + recorded.getType() + " on " + recorded.getStockCode()
                    + " has been performed or is on a recorded trade, so only its stock name, description and announcement date can be"
                    + " corrected; this changes " + String.join(", ", changed));
        }
    }

    /** The ISINs the correction names that the action did not; one it already put on file has to stay as it is. */
    static List<IssuedIsin> addedIsins(CorporateActionEntity recorded, CorporateActionEntity corrected) {
        List<IssuedIsin> onFile = IssuedIsin.of(recorded);
        List<IssuedIsin> named = IssuedIsin.of(corrected);
        List<IssuedIsin> lost = onFile.stream().filter(issued -> !named.contains(issued)).toList();
        if (!lost.isEmpty()) {
            throw CorporateActionRefusal.ofIsins(lost.stream().map(IssuedIsin::putOnFile).toList(), "Recording the " + recorded.getType() + " on " + recorded.getStockCode() + " put on file "
                    + lost.stream().map(IssuedIsin::describe).collect(Collectors.joining(", "))
                    + "; a correction keeps that ISIN, its stock and its day");
        }
        return named.stream().filter(issued -> !onFile.contains(issued)).toList();
    }

    /** A leg without its stock's name, and with 100 and 100.0000 the same share. */
    private static List<CorporateActionLegDto> termsOf(List<CorporateActionLegEntity> legs) {
        return legs.stream().map(leg -> new CorporateActionLegDto(leg.getKind(), leg.getTargetStockCode(), null, leg.getTargetIsin(),
                leg.getRatio(), plain(leg.getCostSharePercent()), leg.getCreditedOn(), plain(leg.getCashPerUnit()),
                plain(leg.getFaceValueTo()), plain(leg.getCallAmount()), leg.getCallDueDate(), leg.getLapseDate())).toList();
    }

    private static BigDecimal plain(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros();
    }
}
