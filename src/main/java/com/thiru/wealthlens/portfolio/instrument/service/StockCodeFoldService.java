package com.thiru.wealthlens.portfolio.instrument.service;

import com.thiru.wealthlens.portfolio.event.service.StockCodeReferences;
import com.thiru.wealthlens.portfolio.instrument.dto.StockCodeFold;
import com.thiru.wealthlens.portfolio.instrument.dto.StockCodeFoldRequest;
import com.thiru.wealthlens.portfolio.instrument.dto.StockMoveRefusal;
import com.thiru.wealthlens.portfolio.instrument.dto.StockMoveRefusal.Reason;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.repository.InstrumentAliasRepository;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Folds one instrument's codes into one (W-532, runbook §1.40): an instrument entered under two codes (a typo, a truncated fund
 * name) has every row moved to the code it keeps, as a recorded rename moves them, but no corporate action is stored or copied,
 * since nothing happened to the instrument. An ISIN names one code, so a fold is what lets both codes' rows carry it (W-522).
 */
@Service
@Log4j2
@Transactional
@RequiredArgsConstructor
public class StockCodeFoldService {

    private final StockRenameService stockRenameService;
    private final StockCodeReferences stockCodeReferences;
    private final InstrumentAliasRepository instrumentAliasRepository;

    public StockCodeFold fold(String stockCode, StockCodeFoldRequest request) {
        String toStockCode = request.toStockCode();
        if (stockCode.equals(toStockCode)) {
            throw StockMoveRefusal.of(Reason.SAME_STOCK, stockCode, toStockCode, stockCode + " cannot be folded into itself");
        }
        refuseTwoIsins(stockCode, toStockCode);
        StockCodeFold moved = stockRenameService.move(stockCode, toStockCode, request.toStockName(), Optional.empty());
        StockCodeReferences.Moved references = stockCodeReferences.move(stockCode, toStockCode, request.toStockName());
        log.info("Folded {} into {}", stockCode, toStockCode);
        return moved.withCorporate(references.actions(), references.guards());
    }

    /** The registry holds one ISIN per code on a day (W-521); a fold would give the kept code both codes' ISINs. */
    private void refuseTwoIsins(String stockCode, String toStockCode) {
        if (!instrumentAliasRepository.findByKindAndStockCode(InstrumentAliasKind.ISIN, stockCode).isEmpty()
                && !instrumentAliasRepository.findByKindAndStockCode(InstrumentAliasKind.ISIN, toStockCode).isEmpty()) {
            throw StockMoveRefusal.of(Reason.BOTH_HAVE_ISIN, stockCode, toStockCode,
                    stockCode + " cannot be folded into " + toStockCode + ": both have an ISIN registered,"
                    + " and the kept code would hold two; remove one before folding");
        }
    }
}
