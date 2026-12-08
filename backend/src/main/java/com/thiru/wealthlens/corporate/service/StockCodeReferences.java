package com.thiru.wealthlens.corporate.service;

import com.thiru.wealthlens.corporate.dto.enums.CorporateActionType;
import com.thiru.wealthlens.corporate.entity.CorporateActionEntity;
import com.thiru.wealthlens.corporate.entity.LastlyPerformedCorporateAction;
import com.thiru.wealthlens.corporate.entity.model.DemergerDetail;
import com.thiru.wealthlens.corporate.repository.CorporateActionRepository;
import com.thiru.wealthlens.corporate.repository.LastlyPerformedCorporateActionRepo;
import java.util.List;
import java.util.Optional;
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
    private final LastlyPerformedCorporateActionRepo lastlyPerformedCorporateActionRepo;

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
        return naming.size();
    }

    /**
     * A guard row moves with its stock. Where the new code already has one for the same user, broker and action, the later
     * date is kept in one row, since the guard is read as one row per key.
     */
    private int moveInGuards(String stockCode, String toStockCode) {
        if (stockCode.equals(toStockCode)) {
            return 0;
        }
        List<LastlyPerformedCorporateAction> guards = lastlyPerformedCorporateActionRepo.findByStockCode(stockCode);
        for (LastlyPerformedCorporateAction guard : guards) {
            Optional<LastlyPerformedCorporateAction> onNewCode = lastlyPerformedCorporateActionRepo.findLastPerformedCA(guard.getEmail(),
                    toStockCode, guard.getAssetType(), guard.getActionType(), guard.getBrokerName());
            if (onNewCode.isEmpty()) {
                guard.setStockCode(toStockCode);
                lastlyPerformedCorporateActionRepo.save(guard);
                continue;
            }
            LastlyPerformedCorporateAction kept = onNewCode.get();
            if (guard.getActionDate().isAfter(kept.getActionDate())) {
                kept.setActionDate(guard.getActionDate());
                lastlyPerformedCorporateActionRepo.save(kept);
            }
            lastlyPerformedCorporateActionRepo.delete(guard);
        }
        return guards.size();
    }
}
