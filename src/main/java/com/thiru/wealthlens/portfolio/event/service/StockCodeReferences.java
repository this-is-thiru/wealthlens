package com.thiru.wealthlens.portfolio.event.service;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.portfolio.event.entity.model.DemergerDetail;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionLegRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Where the corporate side names a stock by its code — the actions recorded on it and the guards of the last one performed —
 * moved to another code (W-356, D-1174). A recorded rename and a fold of one instrument's codes (W-532) both move them, so a table
 * the corporate side adds later is moved by both.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class StockCodeReferences {

    private final CorporateActionRepository corporateActionRepository;
    private final CorporateActionLegRepository corporateActionLegRepository;
    private final AppliedCorporateActionRepository appliedCorporateActionRepository;

    /** How many recorded actions and guards moved. */
    public record Moved(int actions, int guards) {
    }

    public Moved move(String stockCode, String toStockCode, String toStockName) {
        return new Moved(moveInActions(stockCode, toStockCode, toStockName), moveInGuards(stockCode, toStockCode));
    }

    /** Earlier splits, bonuses and demergers name the stock by its code; a rename's own row is the fact and stays. */
    private int moveInActions(String stockCode, String toStockCode, String toStockName) {
        List<CorporateActionEntity> naming = corporateActionRepository.findNaming(stockCode).stream()
                .filter(action -> action.getType() != CorporateActionType.NAME_OR_SYMBOL_CHANGE)
                .toList();
        for (CorporateActionEntity action : naming) {
            if (stockCode.equals(action.getStockCode())) {
                action.setStockCode(toStockCode);
                action.setStockName(toStockName);
            }
            DemergerDetail demerger = action.getDemergerDetail();
            if (demerger != null) {
                if (stockCode.equals(demerger.getMainStockCode())) {
                    demerger.setMainStockCode(toStockCode);
                    demerger.setMainStockName(toStockName);
                }
                demerger.getDemergerStocks().stream().filter(stock -> stockCode.equals(stock.getStockCode())).forEach(stock -> {
                    stock.setStockCode(toStockCode);
                    stock.setStockName(toStockName);
                });
            }
        }
        corporateActionRepository.saveAll(naming);
        moveInLegs(stockCode, toStockCode, toStockName);
        return naming.size();
    }

    private void moveInLegs(String stockCode, String toStockCode, String toStockName) {
        List<CorporateActionLegEntity> legs = corporateActionLegRepository.findByTargetStockCode(stockCode);
        if (legs.isEmpty()) {
            return;
        }
        Set<String> renameActionIds = corporateActionRepository.findAllById(
                        legs.stream().map(CorporateActionLegEntity::getCorporateActionId).collect(Collectors.toSet()))
                .stream()
                .filter(action -> action.getType() == CorporateActionType.NAME_OR_SYMBOL_CHANGE)
                .map(CorporateActionEntity::getId)
                .collect(Collectors.toSet());
        List<CorporateActionLegEntity> toUpdate = legs.stream()
                .filter(leg -> !renameActionIds.contains(leg.getCorporateActionId()))
                .toList();
        toUpdate.forEach(leg -> {
            leg.setTargetStockCode(toStockCode);
            leg.setTargetStockName(toStockName);
        });
        if (!toUpdate.isEmpty()) {
            corporateActionLegRepository.saveAll(toUpdate);
        }
    }

    /** An applied-action ledger row moves with its stock code (W-540c1, C4). */
    private int moveInGuards(String stockCode, String toStockCode) {
        if (stockCode.equals(toStockCode)) {
            return 0;
        }
        List<AppliedCorporateActionEntity> rows = appliedCorporateActionRepository.findByStockCode(stockCode);
        rows.forEach(row -> row.setStockCode(toStockCode));
        appliedCorporateActionRepository.saveAll(rows);
        return rows.size();
    }
}
