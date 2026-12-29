package com.thiru.wealthlens.portfolio.event.service;

import com.thiru.wealthlens.portfolio.event.dto.CorporateActionUseResponse.IsinPutOnFile;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.model.DemergerDetail;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.util.StringUtils;

/**
 * An ISIN that recording an action puts on file for a stock from a day (W-523, C1a): a split, demerger or ISIN change replaces the stock's
 * earlier ISIN, and a demerged company's is its first. A rename is absent, since its ISIN moves when it is performed.
 */
record IssuedIsin(String stockCode, String isin, LocalDate from, boolean replacesEarlier) {

    static List<IssuedIsin> of(CorporateActionEntity action) {
        return switch (action.getType()) {
            case STOCK_SPLIT, ISIN_CHANGE -> replacing(action.getStockCode(), action);
            case DEMERGER -> ofDemerger(action);
            default -> List.of();
        };
    }

    private static List<IssuedIsin> ofDemerger(CorporateActionEntity action) {
        DemergerDetail demerger = action.getDemergerDetail();
        if (demerger == null) {
            return replacing(action.getStockCode(), action);
        }
        String parentCode = StringUtils.hasText(demerger.getMainStockCode()) ? demerger.getMainStockCode() : action.getStockCode();
        List<IssuedIsin> issued = new ArrayList<>(replacing(parentCode, action));
        if (demerger.getDemergerStocks() != null) {
            LocalDate start = action.getAllotmentDate() != null ? action.getAllotmentDate() : action.getExDate();
            demerger.getDemergerStocks().stream().filter(stock -> StringUtils.hasText(stock.getIsin()))
                    .map(stock -> new IssuedIsin(stock.getStockCode(), stock.getIsin(), start, false)).forEach(issued::add);
        }
        return issued;
    }

    private static List<IssuedIsin> replacing(String stockCode, CorporateActionEntity action) {
        return !StringUtils.hasText(action.getToIsin()) ? List.of()
                : List.of(new IssuedIsin(stockCode, action.getToIsin(), action.getExDate(), true));
    }

    IsinPutOnFile putOnFile() {
        return new IsinPutOnFile(stockCode, isin, from);
    }

    String describe() {
        return isin + " for " + stockCode + " from " + from;
    }
}
