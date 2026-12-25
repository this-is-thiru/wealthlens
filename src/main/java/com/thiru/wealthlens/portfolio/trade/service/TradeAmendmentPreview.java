package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.trade.dto.CorrectionEffect;
import com.thiru.wealthlens.portfolio.trade.dto.TradeAmendmentRequest;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What a correction would do, before it is made (W-717): the correction itself, run in a transaction that is always rolled back, so
 * the answer cannot differ from what making it does, and a correction that would be refused is refused here in the same words.
 */
@Service
@Log4j2
@RequiredArgsConstructor
public class TradeAmendmentPreview {

    private final TradeAmendmentService tradeAmendmentService;
    private final PlatformTransactionManager transactionManager;

    public CorrectionEffect effectOf(UserMail userMail, String transactionId, TradeAmendmentRequest request) {
        CorrectionEffect effect = new TransactionTemplate(transactionManager).execute(status -> {
            status.setRollbackOnly();
            return tradeAmendmentService.amend(userMail, transactionId, request).effect();
        });
        log.info("The correction of trade {} was a preview; nothing of it was kept", transactionId);
        return effect;
    }
}
