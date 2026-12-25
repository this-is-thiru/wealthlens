package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.service.CoveredPeriods;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Component;

/**
 * A fund sale whose file rounds units (D-1060, the owner's C6a ruling: "should not cause issue at sell record time"): each units
 * value written to {@code d} decimals is within half of {@code 10^-d} of the true count, so a sale can be written above what its n
 * lots hold by up to {@code (n + 1) × 0.5 × 10^-d} with no unit sold that was not held. Within that, the sale takes every unit held,
 * its money unchanged — the price becomes that over the units held; beyond it, V2 refuses the sale as it would any other. Applied
 * when the row is recorded, at import or on a held row's release (W-440e1), after its key was taken from the row as written.
 */
@Log4j2
@Component
@RequiredArgsConstructor
public class RoundedUnitsSale {

    /** Binary arithmetic's own error on sums of a few decimals, far below any unit a file writes. */
    private static final double ROUNDING_SLACK = 1e-9;

    private final PortfolioRepository portfolioRepository;
    private final CoveredPeriods coveredPeriods;

    /** @param unitDecimals the decimals the file rounds units to; null when its units are the holding's own */
    public void sellWhatIsHeldWhenRoundingExplainsTheExcess(UserMail userMail, AssetRequest request, Integer unitDecimals,
                                                             Integer fileRow) {
        if (request.getTransactionType() != TransactionType.SELL || unitDecimals == null) {
            return;
        }
        List<AssetEntity> lots = portfolioRepository.findEligibleHoldingsForSell(userMail.getEmail(), request.getStockCode(),
                request.getBrokerName(), request.getAccountHolderId(), request.getSegment(), request.getTransactionDate());
        var gaps = coveredPeriods.blockingGaps(userMail.getEmail(), request.getBrokerName(), request.getAccountHolderId());
        sellWhatIsHeldWhenRoundingExplainsTheExcess(request, unitDecimals, fileRow,
                CoveredPeriods.lotsAfterGap(lots, gaps, request.getTransactionDate()));
    }

    void sellWhatIsHeldWhenRoundingExplainsTheExcess(AssetRequest request, int unitDecimals, Integer fileRow,
                                                     List<AssetEntity> lots) {
        double held = lots.stream().mapToDouble(AssetEntity::getQuantity).sum();
        double rounding = (lots.size() + 1) * 0.5 * Math.pow(10, -unitDecimals);
        double written = request.getQuantity();
        double excess = written - held;
        if (held > 0 && excess > 0 && excess <= rounding + ROUNDING_SLACK) {
            request.setQuantity(held);
            request.setPrice(written * request.getPrice() / held);
            log.info("Row {}: sale of {} units written, {} held; within rounding, every unit held is sold", fileRow, written, held);
        }
    }
}
