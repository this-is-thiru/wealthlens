package com.thiru.wealthlens.portfolio.charges.dto.context;

import com.thiru.wealthlens.portfolio.charges.dto.enums.AmountBasis;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Everything the engine needs to price one chargeable event.
 *
 * @param email              whose charges these are. Carried on the context rather than passed
 *                           beside it because a calculator receives nothing else — and the
 *                           deduplication key a scoped charge is levied against is
 *                           {@code {email, accountHolderId, brokerName, stockCode, transactionDate}},
 *                           four parts of which already live here
 * @param orderId            brokerage is capped per order while the engine runs per trade, so
 *                           order-scoped deduplication needs a key
 * @param accountHolderId    whose demat account the trade settles in, by the holder's id (W-502a); part of every
 *                           deduplication scope, because depository charges are levied per account
 * @param corporateActionType non-null when the trade arose from a corporate action. Bonus shares
 *                           and split allotments are issued free, so rules must opt in to charging
 *                           them; a sale, such as a buyback tender, is charged as any sale
 * @param lotSize            1 for cash-segment instruments
 * @param baseAmounts        a charge is a percentage <em>of something</em>, and in derivatives that
 *                           something is not one number — options are priced on premium, futures on
 *                           notional, an exercised option on intrinsic value
 * @param lots               FIFO lots consumed by a disposal; empty for a purchase
 * @param attributes         the open-ended valve. Instrument and user facts arrive here and are
 *                           readable by any rule's eligibility predicate, which is what lets a
 *                           broker-owned rule depend on a scheme attribute
 */
public record ChargeContext(
        String email,
        String transactionId,
        String orderId,
        String stockCode,
        String accountHolderId,
        BrokerName brokerName,
        AssetType assetType,
        TradeSegment segment,
        String exchange,
        String planCode,
        ChargeEvent event,
        LocalDate transactionDate,
        CorporateActionType corporateActionType,
        double quantity,
        double price,
        int lotSize,
        Map<AmountBasis, Double> baseAmounts,
        List<LotSlice> lots,
        Map<String, Object> attributes) {

    /** The attribute holding the {@link InstrumentKind} on file, written by the engine alone ({@code InstrumentAttributes}). */
    public static final String INSTRUMENT_KIND = "instrumentKind";

    /** The amount a rule's basis names, or zero when the context does not carry it. */
    public double amount(AmountBasis basis) {
        if (baseAmounts == null || basis == null) {
            return 0.0;
        }
        return baseAmounts.getOrDefault(basis, 0.0);
    }

    /** What the instrument is, more finely than its asset type; empty when its kind is not on file. */
    public Optional<InstrumentKind> instrumentKind() {
        return attributes == null ? Optional.empty() : Optional.ofNullable((InstrumentKind) attributes.get(INSTRUMENT_KIND));
    }

    /** Sell the original lot on the purchase day. Only the disposal price and turnover change (W-778). */
    public ChargeContext soldAtOnce(double salePrice) {
        Map<AmountBasis, Double> amounts = salePrice == price ? baseAmounts
                : Map.of(AmountBasis.TURNOVER, salePrice * quantity * lotSize);
        return new ChargeContext(email, null, null, stockCode, accountHolderId, brokerName, assetType, segment, exchange, planCode,
                ChargeEvent.SELL, transactionDate, null, quantity, salePrice, lotSize, amounts,
                List.of(new LotSlice(quantity, transactionDate, price, null, null)), attributes);
    }

    /** The same sale at another price (W-846). */
    public ChargeContext soldAt(double salePrice) {
        return new ChargeContext(email, transactionId, orderId, stockCode, accountHolderId, brokerName, assetType, segment, exchange,
                planCode, event, transactionDate, corporateActionType, quantity, salePrice, lotSize,
                Map.of(AmountBasis.TURNOVER, salePrice * quantity * lotSize), lots, attributes);
    }

    /**
     * The purchase a lot came from, at this broker (W-846). It names no holder: it is on file already, and a charge taken once a day
     * for each holder would be answered as taken.
     */
    public ChargeContext purchaseOf(LotSlice lot) {
        return new ChargeContext(email, null, null, stockCode, null, brokerName, assetType, segment, exchange, planCode,
                ChargeEvent.BUY, lot.acquisitionDate(), null, lot.quantity(), lot.price(), lotSize,
                Map.of(AmountBasis.TURNOVER, lot.price() * lot.quantity() * lotSize), List.of(), attributes);
    }

    /** The same event carrying {@code replacement} as its attributes. */
    public ChargeContext withAttributes(Map<String, Object> replacement) {
        return new ChargeContext(email, transactionId, orderId, stockCode, accountHolderId, brokerName, assetType, segment, exchange,
                planCode, event, transactionDate, corporateActionType, quantity, price, lotSize, baseAmounts, lots, replacement);
    }

    /** Whether this event arose from a corporate action rather than an ordinary trade. */
    public boolean isCorporateAction() {
        return corporateActionType != null;
    }
}
