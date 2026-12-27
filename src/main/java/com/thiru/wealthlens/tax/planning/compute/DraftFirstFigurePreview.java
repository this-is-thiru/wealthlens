package com.thiru.wealthlens.tax.planning.compute;

import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * An estimate that keeps no draft (W-757): the first figure itself, run in a transaction that is always rolled back, so the two cannot
 * differ and a person who already has a draft for the year gets no second one.
 */
@Service
@Log4j2
@RequiredArgsConstructor
public class DraftFirstFigurePreview {

    /** Every draft needs a label; this one is never seen. */
    private static final String LABEL = "Estimate";

    private final DraftFirstFigureService firstFigureService;
    private final PlatformTransactionManager transactionManager;

    /** @throws com.thiru.wealthlens.shared.exception.BadRequestException where the first figure would be refused */
    public FirstFigurePreview of(String email, String profileId, int taxYearStart, FirstFigurePreviewRequest request) {
        FirstFigurePreview preview = new TransactionTemplate(transactionManager).execute(status -> {
            status.setRollbackOnly();
            DraftFirstFigure figure = firstFigureService.firstFigure(email, profileId, taxYearStart,
                    new DraftFirstFigureRequest(LABEL, request.grossPay(), request.dueDate()));
            return new FirstFigurePreview(figure.figures().stream().map(FirstFigurePreview.Estimate::of).toList());
        });
        log.info("A first figure for {} was a preview; no draft was kept", taxYearStart);
        return preview;
    }
}
