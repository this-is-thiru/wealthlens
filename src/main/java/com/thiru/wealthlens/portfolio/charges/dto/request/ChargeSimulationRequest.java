package com.thiru.wealthlens.portfolio.charges.dto.request;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.thiru.wealthlens.portfolio.charges.dto.context.LotSlice;
import com.thiru.wealthlens.portfolio.charges.dto.enums.AmountBasis;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.shared.dto.AmountLimit;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

/**
 * A trade to price without recording it.
 *
 * <p>Most fields mirror {@code ChargeContext}. Two are worth stating plainly:
 *
 * <p>{@code accountHolderId} is optional, and what it changes is deduplication. The user is the caller, from the token
 * (W-382a); supplied — a holder of the caller's, by its id (W-502a) — a scoped charge such as the depository fee is checked against the charges already recorded for
 * that holder of the caller's that day, so the answer is what a <em>second</em> sale would really cost. Omitted, every
 * scoped charge is priced as a first occurrence — the more expensive of the two, which is the safer way to be wrong.
 *
 * <p>{@code baseAmounts} is optional and, when omitted, derived as price × quantity × lot size.
 * Derivatives are why it can be stated instead: an option is charged on its premium, a future on
 * its notional, and pricing an option on notional is wrong by orders of magnitude rather than by
 * paise.
 */
@Data
@NoArgsConstructor
@ToString
public class ChargeSimulationRequest {

    private String accountHolderId;

    private String stockCode;

    private String orderId;

    private BrokerName brokerName;

    private AssetType assetType;

    private TradeSegment segment;

    private String exchange;

    private String planCode;

    private ChargeEvent event;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate transactionDate;

    /** Set when the trade arose from a corporate action, which rules must opt in to charging. */
    private CorporateActionType corporateActionType;

    @AmountLimit
    private double quantity;

    /** Required, and 0 is a real price: bonus shares and split allotments are issued free (W-365). */
    @AmountLimit
    private Double price;

    /** 1 for cash-segment instruments; unset is read as 1 rather than as zero. */
    private int lotSize;

    private Map<AmountBasis, Double> baseAmounts;

    /**
     * The FIFO lots this disposal consumed, newest rules aside.
     *
     * <p>Optional, and only charges conditioned on how long a holding was held read them — exit
     * load being the one that exists today. Omitted, a {@code perLot} rule evaluates zero times and
     * therefore charges nothing, which is the right answer for a purchase and the wrong one for a
     * redemption whose lots the caller simply did not send. Supplying them is what makes the
     * holding-period predicate answerable here rather than only in the trade path.
     *
     * <p>Their quantities must add up to {@code quantity}: a disposal partly accounted for prices
     * the shortfall at nothing and returns a confidently small number.
     */
    private List<LotSlice> lots;

    /** Instrument and user facts a rule's eligibility predicate can read. */
    private Map<String, Object> attributes;
}
