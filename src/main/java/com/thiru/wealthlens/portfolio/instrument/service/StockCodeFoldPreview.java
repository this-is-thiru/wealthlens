package com.thiru.wealthlens.portfolio.instrument.service;

import com.thiru.wealthlens.portfolio.instrument.dto.StockCodeFold;
import com.thiru.wealthlens.portfolio.instrument.dto.StockCodeFoldRequest;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What folding one stock code into another would move (W-755): the fold itself, run in a transaction that is always rolled back, since a
 * fold cannot be undone. One that would be refused is refused here in the same words.
 */
@Service
@Log4j2
@RequiredArgsConstructor
public class StockCodeFoldPreview {

    private final StockCodeFoldService stockCodeFoldService;
    private final EntityManager entityManager;
    private final PlatformTransactionManager transactionManager;

    public StockCodeFold of(String stockCode, StockCodeFoldRequest request) {
        StockCodeFold effect = new TransactionTemplate(transactionManager).execute(status -> {
            status.setRollbackOnly();
            StockCodeFold moved = stockCodeFoldService.fold(stockCode, request);
            // Written before the rollback, so a row the database refuses is refused now and not at the fold
            entityManager.flush();
            return moved;
        });
        log.info("The fold of {} was a preview; nothing of it was kept", stockCode);
        return effect;
    }
}
