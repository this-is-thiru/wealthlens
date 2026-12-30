package com.thiru.wealthlens.tax.planning.workspace;

import com.thiru.wealthlens.portfolio.trade.dto.IntradayTradeDay;
import com.thiru.wealthlens.portfolio.trade.dto.SaleWithoutFacts;
import com.thiru.wealthlens.portfolio.trade.dto.enums.MissingSaleFact;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.shared.exception.RefusalFacts;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Why a draft cannot be computed yet, as facts beside the sentence (W-819).
 *
 * @param stockCode the stock whose trade stands in the way; empty where none does
 * @param tradedOn the day of that trade
 * @param transactionId that trade, where one alone stands in the way and its row names it
 * @param stockName the stock's name on file (W-930); empty while it has none, or no stock stands in the way
 */
public record ComputationRefusal(Reason reason, Optional<String> stockCode, Optional<LocalDate> tradedOn, Optional<String> transactionId,
        Optional<String> stockName) implements RefusalFacts {

    /** What is missing or does not fit. The first four are a sale's {@link MissingSaleFact}. */
    public enum Reason {
        FUND_SHARES_NOT_REGISTERED,
        BOND_FACTS_NOT_REGISTERED,
        COST_NOT_KNOWN,
        CHARGES_WITHOUT_BREAKDOWN,
        /** More was bought than sold intraday on one day, or less. */
        SAME_DAY_TRADES_NOT_MATCHED,
        LAST_DAY_TO_FILE_NOT_ENTERED
    }

    public static ExplainedRefusalException of(SaleWithoutFacts sale, Optional<String> stockName) {
        Reason reason = switch (sale.reason()) {
            case FUND_SHARES_NOT_REGISTERED -> Reason.FUND_SHARES_NOT_REGISTERED;
            case BOND_FACTS_NOT_REGISTERED -> Reason.BOND_FACTS_NOT_REGISTERED;
            case COST_NOT_KNOWN -> Reason.COST_NOT_KNOWN;
            case CHARGES_WITHOUT_BREAKDOWN -> Reason.CHARGES_WITHOUT_BREAKDOWN;
        };
        return new ExplainedRefusalException(sale.missing(), new ComputationRefusal(reason, Optional.ofNullable(sale.stockCode()),
                Optional.of(sale.soldOn()), sale.saleTransactionId(), stockName));
    }

    public static ExplainedRefusalException notMatched(IntradayTradeDay day, Optional<String> stockName) {
        return new ExplainedRefusalException("The intraday trades of " + day.stockCode() + " on " + day.tradedOn() + " at "
                + day.brokerName() + " are not squared off: " + day.quantityBought() + " bought, " + day.quantitySold()
                + " sold. Correct them, or record what was delivered as a delivery trade, so the year's tax can be computed",
                new ComputationRefusal(Reason.SAME_DAY_TRADES_NOT_MATCHED, Optional.of(day.stockCode()), Optional.of(day.tradedOn()),
                        Optional.empty(), stockName));
    }

    static ExplainedRefusalException noLastDayToFile() {
        return new ExplainedRefusalException("A computation needs the draft's /filing/dueDate",
                new ComputationRefusal(Reason.LAST_DAY_TO_FILE_NOT_ENTERED, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));
    }
}
