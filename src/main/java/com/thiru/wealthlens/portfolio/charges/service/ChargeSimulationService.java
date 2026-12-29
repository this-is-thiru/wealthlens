package com.thiru.wealthlens.portfolio.charges.service;

import com.thiru.wealthlens.portfolio.charges.dto.FeeCalculationRefusal;
import com.thiru.wealthlens.portfolio.charges.dto.FeeCalculationRefusal.Reason;
import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeComputation;
import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeContext;
import com.thiru.wealthlens.portfolio.charges.dto.context.LotSlice;
import com.thiru.wealthlens.portfolio.charges.dto.enums.AmountBasis;
import com.thiru.wealthlens.portfolio.charges.dto.enums.ChargeEvent;
import com.thiru.wealthlens.portfolio.charges.dto.request.BrokerComparisonRequest;
import com.thiru.wealthlens.portfolio.charges.dto.request.ChargeSimulationRequest;
import com.thiru.wealthlens.portfolio.charges.dto.response.ApplicableRateCards;
import com.thiru.wealthlens.portfolio.charges.dto.response.BrokerComparison;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeBreakdownResponse;
import com.thiru.wealthlens.portfolio.charges.dto.response.ChargeScheduleResponse;
import com.thiru.wealthlens.portfolio.charges.engine.ChargeEngine;
import com.thiru.wealthlens.portfolio.charges.engine.ChargeScheduleResolver;
import com.thiru.wealthlens.portfolio.charges.engine.InstrumentAttributes;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.DoubleFunction;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;

/**
 * Prices a trade without recording it.
 *
 * <p>What makes this worth a service rather than a controller method is that it writes nothing:
 * it holds the engine and no repository, so a dry run cannot leave a charge behind however the
 * engine changes underneath it. That is asserted, not assumed — {@code ChargeSimulationServiceTest}
 * reads this class's fields and fails if a repository ever appears among them.
 *
 * <p>Not {@code @Transactional}, for the same reason. There is nothing to commit, and declaring a
 * transaction around a read-only path would suggest otherwise to the next reader.
 *
 * <p>Missing input is rejected rather than defaulted. The one that matters is the transaction date:
 * it selects the rate card, so quietly substituting today would price a trade from two years ago
 * against this year's rates and return a confident wrong number.
 *
 * <p>The same reasoning governs the FIFO lots. They are optional — a purchase consumes none, and
 * only holding-period charges read them — but a set that does not describe the disposal is rejected
 * rather than priced, because every way of getting them wrong makes the charge smaller rather than
 * making the request fail.
 */
@Log4j2
@Service
@RequiredArgsConstructor
public class ChargeSimulationService {

    /**
     * A single unit's worth of rounding, at the precision fund units are quoted to.
     *
     * <p>A {@code BigDecimal} rather than a {@code double} for the same reason the engine's
     * arithmetic is: {@code 1e-4} is not exactly representable in binary, so a comparison against it
     * has a boundary no input can land on — untestable, and quietly asymmetric about which side a
     * given pair of quantities falls.
     */
    private static final BigDecimal LOT_QUANTITY_TOLERANCE = new BigDecimal("0.0001");

    /** A fund is priced to four decimals. */
    private static final int PRICE_DECIMALS = 4;

    /** Bound repeated engine calls even for a card whose fees increase faster than proceeds. */
    private static final int MAX_SALE_QUOTES = 12;

    private final ChargeScheduleResolver scheduleResolver;
    private final InstrumentAttributes instrumentAttributes;
    private final ChargeEngine chargeEngine;
    private final AccountHolders accountHolders;

    /** Resolve each card independently so the user can still see statutory rates for a broker with no card. */
    public ApplicableRateCards rateCards(String email, ChargeSimulationRequest request) {
        ChargeContext context = instrumentAttributes.describe(singleBrokerTrade(email, request));
        return new ApplicableRateCards(scheduleResolver.resolve(context).map(ChargeScheduleResponse::from),
                scheduleResolver.resolveStatutory(context).map(ChargeScheduleResponse::from));
    }

    private ChargeContext singleBrokerTrade(String email, ChargeSimulationRequest request) {
        validate(request);
        require(request.getBrokerName() != null, Reason.MISSING, "brokerName", "brokerName is required to pick a rate card");
        requireOwnHolder(email, request);

        return toContext(email, request, request.getBrokerName());
    }

    public ChargeBreakdownResponse simulate(String email, ChargeSimulationRequest request) {
        ChargeContext context = singleBrokerTrade(email, request);
        ChargeComputation computation = chargeEngine.compute(context);

        log.debug("Simulated {} {} on {} for {}: {} charged across {} lines",
                request.getEvent(), request.getStockCode(), request.getTransactionDate(),
                request.getBrokerName(), computation.total(), computation.lines().size());

        return ChargeBreakdownResponse.from(computation);
    }

    /** @throws BadRequestException if the trade names a broker too, since which was meant is not known */
    public List<BrokerComparison> compareBrokers(String email, BrokerComparisonRequest request) {
        ChargeSimulationRequest trade = request.trade();
        validate(trade);
        require(trade.getBrokerName() == null, Reason.NOT_EXPECTED, "brokerName", "Name the brokers in brokerNames alone, not on the trade");
        requireOwnHolder(email, trade);
        return request.brokerNames().stream().distinct().map(broker -> compared(toContext(email, trade, broker))).toList();
    }

    private BrokerComparison compared(ChargeContext context) {
        ChargeComputation charges = chargeEngine.compute(context);
        Optional<Double> selling = context.event() != ChargeEvent.BUY || charges.resolution().isUnresolved() ? Optional.empty()
                : totalOf(chargeEngine.compute(context.soldAtOnce(context.price())));
        Optional<Double> buying = context.event() != ChargeEvent.SELL || charges.resolution().isUnresolved() ? Optional.empty()
                : buyingCharges(context);
        Optional<Double> breakEven = context.event() == ChargeEvent.BUY
                ? selling.flatMap(sale -> breakEvenPrice(context, costOfPurchase(context, charges.total()), sale, context::soldAtOnce))
                : buying.flatMap(bought -> breakEvenPrice(context, costOfLots(context, bought), 0, context::soldAt));
        return new BrokerComparison(context.brokerName(), ChargeBreakdownResponse.from(charges), selling, buying, breakEven);
    }

    private static Optional<Double> totalOf(ChargeComputation computation) {
        return Optional.of(computation).filter(priced -> !priced.resolution().isUnresolved()).map(ChargeComputation::total);
    }

    /** What buying the sale's lots was charged; empty where no lot is given or one's day has no rates. A lot allotted free had no purchase. */
    private Optional<Double> buyingCharges(ChargeContext sale) {
        if (sale.lots().isEmpty()) {
            return Optional.empty();
        }
        BigDecimal total = BigDecimal.ZERO;
        for (LotSlice lot : sale.lots()) {
            if (lot.price() > 0) {
                Optional<Double> charged = totalOf(chargeEngine.compute(sale.purchaseOf(lot)));
                if (charged.isEmpty()) {
                    return Optional.empty();
                }
                total = total.add(BigDecimal.valueOf(charged.get()));
            }
        }
        return Optional.of(total.doubleValue());
    }

    private static BigDecimal unitsOf(ChargeContext trade) {
        return BigDecimal.valueOf(trade.quantity()).multiply(BigDecimal.valueOf(trade.lotSize()));
    }

    private static BigDecimal costOfPurchase(ChargeContext bought, double buying) {
        return BigDecimal.valueOf(bought.price()).multiply(unitsOf(bought)).add(BigDecimal.valueOf(buying));
    }

    private static BigDecimal costOfLots(ChargeContext sale, double buying) {
        return sale.lots().stream().map(lot -> BigDecimal.valueOf(lot.price()).multiply(BigDecimal.valueOf(lot.quantity()))
                .multiply(BigDecimal.valueOf(sale.lotSize()))).reduce(BigDecimal.valueOf(buying), BigDecimal::add);
    }

    /**
     * The price from which a sale brings back what the units cost and its own charges, searched upwards from the cost and {@code selling},
     * the first guess at those charges. A guess above them would stop the search at a price higher than needed. A stated premium or settlement
     * amount does not say how it changes with price. Never replace it with turnover.
     */
    private Optional<Double> breakEvenPrice(ChargeContext trade, BigDecimal cost, double selling, DoubleFunction<ChargeContext> soldAt) {
        if (trade.baseAmounts().size() != 1
                || Double.compare(trade.amount(AmountBasis.TURNOVER), trade.price() * trade.quantity() * trade.lotSize()) != 0
                || !trade.baseAmounts().containsKey(AmountBasis.TURNOVER)) {
            return Optional.empty();
        }
        BigDecimal units = unitsOf(trade);
        BigDecimal required = cost.add(BigDecimal.valueOf(selling));
        for (int attempt = 0; attempt < MAX_SALE_QUOTES; attempt++) {
            BigDecimal price = required.divide(units, PRICE_DECIMALS, RoundingMode.CEILING);
            double quote = price.doubleValue();
            if (!Double.isFinite(quote) || !Double.isFinite(quote * trade.quantity() * trade.lotSize())) {
                return Optional.empty();
            }
            ChargeComputation sale = chargeEngine.compute(soldAt.apply(quote));
            if (sale.resolution().isUnresolved()) {
                return Optional.empty();
            }
            required = cost.add(BigDecimal.valueOf(sale.total()));
            if (BigDecimal.valueOf(quote).multiply(units).compareTo(required) >= 0) {
                return Optional.of(quote);
            }
        }
        return Optional.empty();
    }

    private void requireOwnHolder(String email, ChargeSimulationRequest request) {
        Optional.ofNullable(request.getAccountHolderId()).ifPresent(holderId -> accountHolders.resolve(email, Optional.of(holderId)));
    }

    private static void validate(ChargeSimulationRequest request) {
        if (request == null) {
            throw new BadRequestException("A trade to simulate must be supplied");
        }
        require(request.getAssetType() != null, Reason.MISSING, "assetType", "assetType is required to pick a rate card");
        require(request.getEvent() != null, Reason.MISSING, "event", "event is required: a charge applies to a buy or a sell, not to both");
        require(request.getTransactionDate() != null, Reason.MISSING, "transactionDate",
                "transactionDate is required: it selects the rate card in force, and defaulting it "
                        + "would price a backfilled trade against today's rates");
        require(request.getQuantity() > 0, Reason.NOT_ABOVE_NIL, "quantity", "quantity must be greater than zero");
        require(request.getPrice() != null, Reason.MISSING, "price", "price is required; it may be 0 for a free allotment");
        require(request.getPrice() >= 0, Reason.BELOW_NIL, "price", "price must not be negative");
        requireStockOnATrade(request);
        validateLots(request);
    }

    /**
     * A buy or a sell names its scrip: without it no instrument is found, so a scheme's own charge, such as an exit load,
     * would be silently absent (W-365). An account event such as an AMC cycle names none, and a share may leave it out: its charges are
     * the broker's and the law's, never its own (W-771). An exchange-traded fund, also {@code EQUITY}, is then priced as a share.
     */
    private static void requireStockOnATrade(ChargeSimulationRequest request) {
        boolean isTrade = request.getEvent() == ChargeEvent.BUY || request.getEvent() == ChargeEvent.SELL;
        boolean namesStock = request.getStockCode() != null && !request.getStockCode().isBlank();
        require(!isTrade || namesStock || request.getAssetType() == AssetType.EQUITY, Reason.MISSING, "stockCode",
                "stockCode is required on a BUY or a SELL of anything but a share: it finds the scheme's own charges, such as an exit load");
    }

    /**
     * Lots are optional; supplied, they have to describe the disposal they claim to.
     *
     * <p>Every check here exists because the engine's failure mode is silence. A lot with no
     * acquisition date, one acquired after the disposal, or a set that does not add up all produce
     * a smaller charge rather than an error — and a smaller charge from an endpoint whose whole
     * purpose is answering "what will this cost?" is worse than no answer.
     */
    private static void validateLots(ChargeSimulationRequest request) {
        List<LotSlice> lots = request.getLots();
        if (lots == null || lots.isEmpty()) {
            return;
        }

        BigDecimal accounted = BigDecimal.ZERO;
        for (int index = 0; index < lots.size(); index++) {
            LotSlice lot = lots.get(index);
            requireOfLot(lot != null, Reason.MISSING, "lots", index, "a lot must not be null");
            requireOfLot(lot.acquisitionDate() != null, Reason.MISSING, "acquisitionDate", index,
                    "every lot needs an acquisitionDate: it is what a holding-period charge is measured from");
            requireOfLot(!lot.acquisitionDate().isAfter(request.getTransactionDate()), Reason.BOUGHT_AFTER_THE_SALE, "acquisitionDate", index,
                    "a lot acquired on " + lot.acquisitionDate() + " cannot be disposed of on "
                            + request.getTransactionDate());
            requireOfLot(lot.quantity() > 0, Reason.NOT_ABOVE_NIL, "quantity", index, "every lot needs a quantity greater than zero");
            requireOfLot(lot.price() >= 0, Reason.BELOW_NIL, "price", index, "a lot price must not be negative");
            requireOfLot(lot.unitsSoldBefore() >= 0, Reason.BELOW_NIL, "unitsSoldBefore", index, "a lot's unitsSoldBefore must not be negative");
            requireOfLot(lot.unitsAllotted() + LOT_QUANTITY_TOLERANCE.doubleValue() >= lot.unitsSoldBefore() + lot.quantity(),
                    Reason.MORE_SOLD_THAN_ALLOTTED, "unitsAllotted", index,
                    "a lot's unitsAllotted must cover its unitsSoldBefore and its quantity");
            accounted = accounted.add(BigDecimal.valueOf(lot.quantity()));
        }

        // Fractional units are the norm for the asset class exit load belongs to, so this compares
        // within a unit's rounding rather than exactly.
        BigDecimal declared = BigDecimal.valueOf(request.getQuantity());
        require(accounted.subtract(declared).abs().compareTo(LOT_QUANTITY_TOLERANCE) <= 0, Reason.LOTS_DO_NOT_ADD_UP, "lots",
                "the lots supplied account for " + trim(accounted) + " units but the trade disposes of "
                        + trim(declared) + "; the difference would be priced at nothing");
    }

    /** Renders a quantity the way the caller wrote it, so the message can be matched to the input. */
    private static String trim(BigDecimal quantity) {
        return quantity.stripTrailingZeros().toPlainString();
    }

    private static void require(boolean condition, Reason reason, String field, String message) {
        if (!condition) {
            throw FeeCalculationRefusal.of(reason, field, message);
        }
    }

    private static void requireOfLot(boolean condition, Reason reason, String field, int lot, String message) {
        if (!condition) {
            throw FeeCalculationRefusal.ofLot(reason, field, lot, message);
        }
    }

    private static ChargeContext toContext(String email, ChargeSimulationRequest request, BrokerName brokerName) {
        int lotSize = request.getLotSize() > 0 ? request.getLotSize() : 1;

        return new ChargeContext(
                email,
                null,
                request.getOrderId(),
                Optional.ofNullable(request.getStockCode()).filter(code -> !code.isBlank()).orElse(null),
                request.getAccountHolderId(),
                brokerName,
                request.getAssetType(),
                request.getSegment(),
                request.getExchange(),
                request.getPlanCode(),
                request.getEvent(),
                request.getTransactionDate(),
                request.getCorporateActionType(),
                request.getQuantity(),
                request.getPrice(),
                lotSize,
                baseAmounts(request, lotSize),
                request.getLots() == null ? List.of() : List.copyOf(request.getLots()),
                request.getAttributes() == null ? new HashMap<>() : new HashMap<>(request.getAttributes()));
    }

    /**
     * Stated bases win outright. A derivatives trade carries several — premium, notional, intrinsic
     * — and merging a derived turnover into them would hand a rule a base it did not ask for.
     */
    private static Map<AmountBasis, Double> baseAmounts(ChargeSimulationRequest request, int lotSize) {
        if (request.getBaseAmounts() != null && !request.getBaseAmounts().isEmpty()) {
            return new EnumMap<>(request.getBaseAmounts());
        }

        Map<AmountBasis, Double> derived = new EnumMap<>(AmountBasis.class);
        derived.put(AmountBasis.TURNOVER, request.getPrice() * request.getQuantity() * lotSize);
        return derived;
    }
}
