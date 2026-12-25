package com.thiru.wealthlens.portfolio.trade.dto;

import com.thiru.wealthlens.portfolio.profitloss.dto.SideCharges;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.time.LocalDate;
import org.springframework.modulith.NamedInterface;

/**
 * One stock's intraday trades at one broker on one day, as recorded: what the tax side taxes them from (W-615). Facts only — no
 * profit, and no word on which charges are deducted. Where the two quantities differ the day is not squared off, and the reader
 * decides what that means.
 *
 * @param quantityBought the shares bought intraday that day
 * @param quantitySold the shares sold intraday that day
 * @param purchaseRupees what every share bought cost, to the paisa, charges apart
 * @param considerationRupees what the sales fetched, to the paisa, charges apart
 * @param acquisition what the buys were charged
 * @param transfer what the sales were charged
 */
@NamedInterface(name = "gains", propagate = false)
public record IntradayTradeDay(String stockCode, BrokerName brokerName, LocalDate tradedOn, double quantityBought,
        double quantitySold, double purchaseRupees, double considerationRupees, SideCharges acquisition, SideCharges transfer) {

    public IntradayTradeDay {
        if (stockCode == null || stockCode.isBlank() || brokerName == null || tradedOn == null || acquisition == null
                || transfer == null) {
            throw new IllegalArgumentException("An intraday day needs its stock, broker, day and both sides' charges; pass"
                    + " SideCharges.NONE for a side that bore none");
        }
        purchaseRupees = TMoney.scale(purchaseRupees);
        considerationRupees = TMoney.scale(considerationRupees);
    }
}
