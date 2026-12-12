package com.thiru.wealthlens.portfolio.service.rebuild;

import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.StockLastTrade;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.LocalDate;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;

/**
 * A trade dated before its key's last recorded trade rebuilds the key (W-540d2c, W-540 C5): the stored lots and outcomes
 * become the date-ordered replay instead of FIFO over whatever was left when the later trade was recorded. Called by
 * {@code PortfolioService} after the trade is recorded, inside the trade's own transaction, so a rolled-back trade leaves no
 * rebuild. An in-order trade (the common case) is not late: its own date is the key's latest, so the key is not replayed.
 *
 * <p>A key the replay cannot rebuild, or one holding a V1 or flowless trade, is refused by the writer unchanged (d2a, Q-d2a a):
 * the trade stands as the trade path recorded it, and no correction is written.
 */
@Service
@Log4j2
@RequiredArgsConstructor
public class LateTradeRebuild {

    private final TransactionRepository transactionRepository;
    private final HoldingRebuild holdingRebuild;

    /** Rebuilds the trade's key when the trade's date is before that key's latest recorded trade; otherwise does nothing. */
    public void rebuildIfLate(UserMail userMail, AssetRequest assetRequest) {
        String email = userMail.getEmail();
        Optional<LocalDate> lastTradeDate = transactionRepository
                .findLastTradeDates(email, assetRequest.getBrokerName(), assetRequest.getAccountHolderId()).stream()
                .filter(row -> row.stockCode().equals(assetRequest.getStockCode()))
                .map(StockLastTrade::lastTradeDate).findFirst();
        if (lastTradeDate.isPresent() && assetRequest.getTransactionDate().isBefore(lastTradeDate.get())) {
            HoldingKey key = new HoldingKey(email, assetRequest.getStockCode(), assetRequest.getBrokerName(),
                    assetRequest.getAccountHolderId());
            log.info("Late trade of {} on {} dated {}: rebuilding its key", key.stockCode(), key.brokerName(),
                    assetRequest.getTransactionDate());
            holdingRebuild.rebuild(userMail, key);
        }
    }
}
