package com.thiru.wealthlens.tax.engine.input;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What the portfolio says about capital gains, pinned.
 *
 * <h2>Gross buckets, never tax</h2>
 *
 * <p>{@code 13-edge-cases.md} R-10 and {@code 15-review-findings.md} F5. {@code portfolio} owns
 * which disposals happened, their dates, what they fetched, the FIFO cost basis and the charges; the tax side
 * owns which charges reduce the gain (s.72; W-162a), the rate basis, ss.196/197/198, the surcharge split and s.108(2)
 * set-off. So every figure
 * here is a <b>gross amount with the facts the law turns on</b>, and no figure here is a tax: which part of the head a
 * bucket falls in is the rule data's (D-289).
 *
 * <p>Losses carried in from earlier years are not here: what earlier returns absorbed is the tax side's history,
 * held in {@link LedgerSnapshot#capitalLossCarriedForward} (D-247).
 *
 * <h2>Pinned, not live</h2>
 *
 * <p>{@code 11-filing-drafts.md} F4.1. A draft computed in September and reopened in January must
 * not silently change because the portfolio moved, so a computation pins the summary it ran
 * against. {@link #asOf} and {@link #portfolioComputationRef} are what make that pin checkable
 * later; the "portfolio has changed since you last computed" prompt is a comparison of two
 * {@code asOf}s, not a recomputation.
 *
 * <p>A {@code tax.engine}-owned projection of {@code portfolio}'s published read-model (decision
 * <b>D-024</b>). It carries facts only: whether the capital-gains head takes a bucket, and its
 * term, are the engine's rule data (W-160a, D-363; D-305), and {@code portfolio} no longer
 * classifies a disposal at all (W-160b – f).
 *
 * @param buckets the disposals, bucket by bucket; may be empty, never null
 * @param asOf when the portfolio computed this
 * @param portfolioComputationRef the portfolio's own reference for the run, so a pinned figure can
 *     be traced back to what produced it
 * @param valuationsByBucket dated instrument values and their availability by zero-based bucket index
 * @param giftsMade the lots gifted in the year (W-581)
 * @param intradayTrades shares bought and sold on one day without delivery: no capital gain, but pinned with the same
 *     portfolio run (W-448)
 */
public record CapitalGainsInput(
        List<Bucket> buckets,
        Instant asOf,
        String portfolioComputationRef,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<Integer, InstrumentValues> valuationsByBucket,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) @OmittedFromFingerprintWhenEmpty List<GiftMade> giftsMade,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) @OmittedFromFingerprintWhenEmpty List<IntradayTrade> intradayTrades) {

    public CapitalGainsInput(List<Bucket> buckets, Instant asOf, String portfolioComputationRef) {
        this(buckets, asOf, portfolioComputationRef, Map.of(), List.of());
    }

    public CapitalGainsInput(List<Bucket> buckets, Instant asOf, String portfolioComputationRef,
                             Map<Integer, InstrumentValues> valuationsByBucket, List<GiftMade> giftsMade) {
        this(buckets, asOf, portfolioComputationRef, valuationsByBucket, giftsMade, List.of());
    }

    public CapitalGainsInput(List<Bucket> buckets, Instant asOf, String portfolioComputationRef,
                             Map<Integer, InstrumentValues> valuationsByBucket) {
        this(buckets, asOf, portfolioComputationRef, valuationsByBucket, List.of());
    }

    /** One lot slice the taxpayer gifted in the year (W-581, D-1515): facts for {@code RS-CG-GIFT-TRANSFER}. */
    public record GiftMade(String assetKind, String acquisitionMode, double quantity, LocalDate givenOn) {
        public GiftMade {
            if (assetKind == null || assetKind.isBlank() || acquisitionMode == null || acquisitionMode.isBlank()
                    || givenOn == null) {
                throw new IllegalArgumentException("A gift made needs its asset kind, acquisition mode and date given");
            }
            if (!Double.isFinite(quantity) || quantity <= 0) {
                throw new IllegalArgumentException("A gift made needs a positive quantity, but was " + quantity);
            }
        }
    }

    /** A seller's IPO offer, the subsequent listing and the evidenced value of this slice at transfer. */
    public record OfferForSale(LocalDate transferredOn, LocalDate listedOn, String exchange, Money transferValue) {
    }

    /** A present choice with no dated value is the holder's explicit actual-cost election. */
    public record ShareChoice(LocalDate acquiredOn, Optional<LocalDate> receivedOn, Optional<LocalDate> valuedOn,
                              Optional<Money> electedValue) {
    }

    /** Dated values, not-listed dates and unavailable observations for a bucket, with its instruments for a refusal. */
    public record InstrumentValues(List<String> stockCodes, List<Valuation> values, Map<LocalDate, String> unavailable,
                                   @JsonInclude(JsonInclude.Include.NON_EMPTY) List<LocalDate> nilValues,
                                   @JsonInclude(JsonInclude.Include.NON_EMPTY) List<LocalDate> notListedOn,
                                   @JsonInclude(JsonInclude.Include.NON_EMPTY) @OmittedFromFingerprintWhenEmpty Optional<OfferForSale> offer,
                                   @JsonInclude(JsonInclude.Include.NON_EMPTY) @OmittedFromFingerprintWhenEmpty Optional<ShareChoice> choice) {
        public InstrumentValues(List<String> stockCodes, List<Valuation> values, Map<LocalDate, String> unavailable,
                                List<LocalDate> nilValues, List<LocalDate> notListedOn) {
            this(stockCodes, values, unavailable, nilValues, notListedOn, Optional.empty(), Optional.empty());
        }

        public InstrumentValues {
            offer = offer == null ? Optional.empty() : offer;
            choice = choice == null ? Optional.empty() : choice;
            stockCodes = List.copyOf(stockCodes);
            values = List.copyOf(values);
            unavailable = Map.copyOf(unavailable);
            nilValues = nilValues == null ? List.of() : List.copyOf(nilValues);
            notListedOn = notListedOn == null ? List.of() : List.copyOf(notListedOn);
        }
    }

    /**
     * Long-term or short-term.
     *
     * <p>The engine derives it per bucket from the bucket's dates and rule set {@code RS-CG-TERM} (1961 s.2(42A); 2025
     * s.2(101); W-088k3, D-305) — never taken from {@code portfolio}. It matters twice: the part rows test it, and
     * {@code SETOFF-INTRA-CG-001} (s.108(2)(a),(b)) is <b>asymmetric</b> — a short-term loss may be set against income
     * from <i>any</i> other capital asset, a long-term loss <i>only</i> against long-term capital gains.
     */
    public enum Term {
        SHORT_TERM,
        LONG_TERM
    }

    /**
     * One bucket of disposals: what they fetched, what they cost and what was charged on them, never a gain or a tax.
     * Which charges reduce the gain is the rule data's ({@code RS-CG-CHARGE}; 2025 s.72; 1961 s.48; W-162a, D-375), so
     * every charge arrives as itself.
     *
     * @param consideration the full value of the consideration the disposals received
     * @param cost their cost, the lots' price as adjusted for corporate actions
     * @param charges every charge on either side, by code; may be empty, never null
     * @param facts what the special-rate provisions turn on; a bucket no rule covers is a blocking error, never a
     *     fallback to slab (R-10)
     * @param stampDutyValue a land or building sale's stamp duty value as entered, which the rule data may put in place of
     *     the consideration (2025 s.78(1); 1961 s.50C(1); W-088g6); empty for any other asset and where none was entered
     * @param agreement a land or building sale's earlier agreement as entered, whose stamp duty value the rule data may
     *     take in place of the one on the registration (2025 s.78(1)(a); 1961 s.50C(1) first and second provisos;
     *     W-088g6b); empty for any other asset and where none was entered
     * @param improvements a land or building sale's improvements as entered, which the rule data decides whether to
     *     deduct (2025 s.72(1)(b), s.90(1)(b); 1961 s.48(ii), s.55(1)(b)(2); W-088g7); empty for any other asset
     * @param valuation a land or building sale's fair market value as entered, which the rule data decides whether to take
     *     as the cost of acquisition (2025 s.90(9)(a), (10); 1961 s.55(2)(b)(i); W-088g8); empty for any other asset and
     *     where none was entered
     * @param previousOwner the previous owner of a land or building its seller received by gift, will or inheritance, as
     *     entered, whose cost, date and improvements the rule data decides whether to take (2025 s.73(1) Table Sl. 1;
     *     1961 s.49(1); W-226); empty for any other asset and for a purchase
     * @param portfolioRuleRef the portfolio's own rule reference, where it has one
     * @param taxedOnReceipt a land or building sale's amount taxed as its seller's income when they received it, as
     *     entered, which the rule data decides whether to take into its cost of acquisition (2025 s.73(1) Table Sl. 17;
     *     1961 s.49(4); W-453b); empty for any other asset and where none was entered
     */
    public record Bucket(
            Money consideration, Money cost, List<Charge> charges, BucketFacts facts,
            Optional<Money> stampDutyValue, Optional<Agreement> agreement, List<Improvement> improvements,
            Optional<Valuation> valuation, Optional<PreviousOwner> previousOwner, Optional<String> portfolioRuleRef,
            Optional<Money> taxedOnReceipt) {

        public Bucket {
            if (consideration == null || cost == null || charges == null) {
                throw new IllegalArgumentException("A capital-gains bucket must carry its consideration, its cost and"
                        + " its charges; pass an empty list for none");
            }
            if (facts == null) {
                throw new IllegalArgumentException(
                        "A capital-gains bucket must carry its facts; without them no rule can place it, and an"
                                + " unplaced bucket is a blocking error, not a fallback to the slab ladder");
            }
            if (stampDutyValue == null || agreement == null) {
                throw new IllegalArgumentException(
                        "Bucket.stampDutyValue and Bucket.agreement may not be null; pass Optional.empty()");
            }
            if (improvements == null) {
                throw new IllegalArgumentException("Bucket.improvements may not be null; pass an empty list for none");
            }
            if (valuation == null || previousOwner == null || portfolioRuleRef == null || taxedOnReceipt == null) {
                throw new IllegalArgumentException("Bucket.valuation, Bucket.previousOwner, Bucket.taxedOnReceipt and"
                        + " Bucket.portfolioRuleRef may not be null; pass Optional.empty()");
            }
            requireAboveNil(taxedOnReceipt);
            charges = List.copyOf(charges);
            improvements = List.copyOf(improvements);
        }

        private static void requireAboveNil(Optional<Money> taxedOnReceipt) {
            if (taxedOnReceipt.filter(taxed -> !taxed.isGreaterThan(Money.ZERO)).isPresent()) {
                throw new IllegalArgumentException("The amount taxed on receipt must be above nil, but was "
                        + taxedOnReceipt.get() + "; pass Optional.empty() where none was taxed");
            }
        }
    }

    /**
     * Capital spending on additions or alterations to a sold asset, as entered; whether it is a cost of improvement — the
     * date it counts from — is the rule data's ({@code RS-CG-IMPROVEMENT}; W-088g7), never decided here.
     *
     * @param improvedOn the date the spending was incurred, which also names the year its cost is indexed from (2025
     *     s.72(8)(c); 1961 s.48 Explanation (iv))
     * @param cost the amount spent; above nil
     */
    public record Improvement(LocalDate improvedOn, Money cost) {

        public Improvement {
            if (improvedOn == null || cost == null) {
                throw new IllegalArgumentException("An improvement needs the date it was made and its cost");
            }
            if (!cost.isGreaterThan(Money.ZERO)) {
                throw new IllegalArgumentException("The improvement made on " + improvedOn + " needs a cost above nil, but was "
                        + cost);
            }
        }
    }

    /**
     * The previous owner of an asset its seller received by gift, will or inheritance, as entered: the last owner who
     * acquired it otherwise (2025 s.73(2)(a); 1961 s.49(1) Explanation). Whether the seller's mode takes this owner's cost,
     * holding and improvements is the rule data's ({@code RS-CG-PREVIOUS-OWNER}; W-226), never decided here.
     *
     * @param acquiredOn the date the previous owner acquired the asset
     * @param cost what it cost them, above nil; empty where it cannot be ascertained (W-453a)
     * @param fairMarketValue the asset's fair market value on {@code acquiredOn}, above nil; present exactly where
     *     {@code cost} is empty — whether it stands for the cost is the rule data's ({@code RS-CG-PREVIOUS-OWNER-VALUE})
     * @param charges their charges on acquiring it, each on the acquisition side, which {@code RS-CG-CHARGE} classes as
     *     it does the seller's; may be empty
     * @param improvements their improvements; may be empty
     */
    public record PreviousOwner(LocalDate acquiredOn, Optional<Money> cost, Optional<Money> fairMarketValue,
            List<Charge> charges, List<Improvement> improvements) {

        public PreviousOwner {
            if (acquiredOn == null || cost == null || fairMarketValue == null || charges == null || improvements == null) {
                throw new IllegalArgumentException("A previous owner needs the date they acquired the asset, its cost or"
                        + " value, their charges and their improvements; pass Optional.empty() and empty lists for none");
            }
            if (cost.isPresent() == fairMarketValue.isPresent()) {
                throw new IllegalArgumentException("A previous owner carries their cost or, where it cannot be ascertained,"
                        + " the fair market value on the day they acquired the asset; one, not both");
            }
            Money amount = cost.or(() -> fairMarketValue).orElseThrow();
            if (!amount.isGreaterThan(Money.ZERO)) {
                throw new IllegalArgumentException("The previous owner's cost or value needs to be above nil, but was "
                        + amount);
            }
            if (charges.stream().anyMatch(charge -> charge.side() != ChargeSide.ACQUISITION)) {
                throw new IllegalArgumentException("A previous owner's charges are on the acquisition side only, but were "
                        + charges);
            }
            charges = List.copyOf(charges);
            improvements = List.copyOf(improvements);
        }
    }

    /**
     * A sold asset's fair market value on a date, as entered with the sale, and its stamp-duty value on that date where one
     * is available. Entering it is the taxpayer's election (D-1214 C1a); whether it is taken as the cost of acquisition —
     * the date it must be for, and the cap — is the rule data's ({@code RS-CG-FAIR-MARKET-VALUE}; W-088g8).
     *
     * @param valuedOn the date the value is for
     * @param fairMarketValue the asset's fair market value on that date; above nil
     * @param stampDutyValue its stamp-duty value on that date; empty where none is available, above nil where given
     */
    public record Valuation(LocalDate valuedOn, Money fairMarketValue, Optional<Money> stampDutyValue,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) Optional<String> exchange,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) Optional<LocalDate> quotedOn) {

        public Valuation(LocalDate valuedOn, Money fairMarketValue, Optional<Money> stampDutyValue) {
            this(valuedOn, fairMarketValue, stampDutyValue, Optional.empty(), Optional.empty());
        }

        public Valuation {
            if (valuedOn == null || fairMarketValue == null || stampDutyValue == null) {
                throw new IllegalArgumentException("A valuation needs the date it is for and a fair market value; pass"
                        + " Optional.empty() for no stamp-duty value");
            }
            exchange = exchange == null ? Optional.empty() : exchange;
            quotedOn = quotedOn == null ? Optional.empty() : quotedOn;
            if (!fairMarketValue.isGreaterThan(Money.ZERO)
                    || stampDutyValue.filter(value -> !value.isGreaterThan(Money.ZERO)).isPresent()) {
                throw new IllegalArgumentException("The valuation for " + valuedOn + " needs a fair market value above nil"
                        + " and a stamp-duty value above nil where one is given, but was " + fairMarketValue + " and "
                        + stampDutyValue);
            }
            if (exchange.isPresent() && exchange.get().isBlank()) {
                throw new IllegalArgumentException("The valuation for " + valuedOn + " cannot name a blank exchange");
            }
            if (quotedOn.isPresent() && quotedOn.get().isAfter(valuedOn)) {
                throw new IllegalArgumentException("The valuation for " + valuedOn + " cannot have quotedOn "
                        + quotedOn.get() + " after valuedOn");
            }
        }
    }

    /**
     * The agreement that fixed a land sale's price before its registration, as entered: its date, the stamp duty value on
     * that date and what was paid by then. Entering it is the taxpayer's choice to be taxed on that value (D-1215 C1a);
     * whether it can be taken — the dates, and which payment modes count — is the rule data's ({@code RS-CG-FULL-VALUE};
     * W-088g6b), never decided here.
     *
     * @param agreedOn the date of the agreement
     * @param stampDutyValue the stamp duty value on that date; above nil
     * @param payments what was paid towards the price, each with its date and mode; may be empty, never null
     */
    public record Agreement(LocalDate agreedOn, Money stampDutyValue, List<Payment> payments) {

        public Agreement {
            if (agreedOn == null || stampDutyValue == null || payments == null) {
                throw new IllegalArgumentException("An agreement needs its date, its stamp duty value and its payments;"
                        + " pass an empty list for none");
            }
            if (!stampDutyValue.isGreaterThan(Money.ZERO)) {
                throw new IllegalArgumentException("The agreement of " + agreedOn + " needs a stamp duty value above nil,"
                        + " but was " + stampDutyValue);
            }
            payments = List.copyOf(payments);
        }
    }

    /**
     * One payment towards a land sale's price, as entered.
     *
     * @param paidOn the date it was paid
     * @param amount what was paid; above nil
     * @param mode how it was paid, as {@code portfolio} names it, such as {@code UPI} or {@code CASH}; which modes count is
     *     the rule data's
     */
    public record Payment(LocalDate paidOn, Money amount, String mode) {

        public Payment {
            if (paidOn == null || amount == null || mode == null || mode.isBlank()) {
                throw new IllegalArgumentException("A payment needs its date, its amount and its mode");
            }
            if (!amount.isGreaterThan(Money.ZERO)) {
                throw new IllegalArgumentException("The payment of " + paidOn + " needs an amount above nil, but was "
                        + amount);
            }
        }
    }

    /** The side of a disposal a charge was levied on. */
    public enum ChargeSide {
        ACQUISITION,
        TRANSFER
    }

    /**
     * One charge on one side of a bucket's disposals, summed over them, as {@code portfolio} recorded it.
     *
     * @param side the buy or the sale
     * @param code the charge catalogue's code, passed through, or {@code MISC} for a charge entered without one
     * @param amount the amount charged; not negative
     */
    public record Charge(ChargeSide side, String code, Money amount) {

        public Charge {
            if (side == null || code == null || code.isBlank() || amount == null) {
                throw new IllegalArgumentException("A charge needs its side, code and amount");
            }
            if (amount.isLessThan(Money.ZERO)) {
                throw new IllegalArgumentException("The charge " + code + " on the " + side + " is negative: " + amount);
            }
        }
    }

    /** Whether a bucket's acquisition date is exact or an upper bound from an opening position (W-597 C1). */
    public enum DateBound {
        EXACT,
        ON_OR_BEFORE
    }

    /**
     * The facts of a bucket the special-rate provisions turn on, as {@code portfolio} recorded them (D-249, D-289).
     * Categories are {@code portfolio}'s own names, passed through: the engine may not see that module's enums, and a
     * kind it learns later must reach the rule data unchanged rather than be collapsed here.
     *
     * @param assetKind the kind of asset, such as {@code EQUITY}
     * @param sttOnAcquisition what the records say of securities transaction tax on the buy, such as {@code PAID},
     *     {@code LEVIED_NIL}, {@code NOT_PAID} or {@code UNKNOWN}
     * @param sttOnTransfer what they say of it on the sale
     * @param acquisitionMode how the lot was acquired, such as {@code PURCHASE} or {@code CORPORATE_ACTION}
     * @param corporateAction the corporate action that created the lot; present exactly when the mode is
     *     {@code CORPORATE_ACTION}
     * @param acquiredOn when the lot was acquired
     * @param transferredOn when the disposals were made — with {@code acquiredOn}, what the term is counted from and
     *     to
     * @param acquisitionVenue where and how the buy was traded, as recorded — what decides whether its STT was
     *     chargeable where the evidence is unknown (D-298)
     * @param transferVenue where and how the sale was traded, as recorded
     * @param counts each counted fact of the asset by its item-fact id, such as a fund's listed equity share in basis points
     *     (W-437a, D-1073); empty for an asset with none
     * @param disposalAction the action recorded on the disposal, if any
     * @param maturesOn the lot's maturity date as recorded, such as a sovereign gold bond's (W-437b, D-1086); empty where the asset
     *     has none or the record predates it
     * @param acquiredOnBound whether {@code acquiredOn} is the exact acquisition date or an upper bound ({@code ON_OR_BEFORE})
     * @param previousOwnerAcquisition how the previous owner acquired the share, such as {@code ON_EXCHANGE},
     *     {@code ALLOTMENT} or {@code UNSTATED} (W-582, D-1491)
     */
    public record BucketFacts(
            String assetKind,
            String sttOnAcquisition,
            String sttOnTransfer,
            String acquisitionMode,
            Optional<String> corporateAction,
            LocalDate acquiredOn,
            LocalDate transferredOn,
            SideVenue acquisitionVenue,
            SideVenue transferVenue,
            Map<String, Long> counts,
            Optional<LocalDate> maturesOn,
            Optional<String> disposalAction,
            DateBound acquiredOnBound,
            String previousOwnerAcquisition) {

        private static final String CORPORATE_ACTION = "CORPORATE_ACTION";

        public BucketFacts {
            if (isBlank(assetKind) || isBlank(sttOnAcquisition) || isBlank(sttOnTransfer) || isBlank(acquisitionMode)
                    || isBlank(previousOwnerAcquisition)
                    || anyNull(corporateAction, acquiredOn, acquiredOnBound, transferredOn, acquisitionVenue, transferVenue,
                            counts, maturesOn, disposalAction)) {
                throw new IllegalArgumentException("A bucket's facts need its asset kind, STT evidence on both sides,"
                        + " acquisition mode, acquisition and transfer dates, date bound and both venues; pass Optional.empty() for"
                        + " no corporate action, SideVenue.UNRECORDED for no venue, an empty map for no counts and Optional.empty() for no maturity");
            }
            counts = Map.copyOf(counts);
            if (corporateAction.isPresent() != CORPORATE_ACTION.equals(acquisitionMode)) {
                throw new IllegalArgumentException("A corporate action is named exactly when the lot was acquired by"
                        + " one, but the mode was " + acquisitionMode + " and the corporate action " + corporateAction);
            }
        }

        private static boolean isBlank(String code) {
            return code == null || code.isBlank();
        }

        private static boolean anyNull(Object... facts) {
            return Arrays.stream(facts).anyMatch(Objects::isNull);
        }
    }

    /**
     * Where and how one side of a disposal was traded, as {@code portfolio} recorded it: the exchange string and the
     * segment's name, passed as is (D-295, D-298). Which exchanges are recognised is the rule data's.
     *
     * @param exchange the exchange the side was recorded on; empty where not recorded
     * @param segment the segment it was recorded in, such as {@code DELIVERY}; empty where not recorded
     */
    public record SideVenue(Optional<String> exchange, Optional<String> segment) {

        /** A side whose record says nothing of where or how it was traded. */
        public static final SideVenue UNRECORDED = new SideVenue(Optional.empty(), Optional.empty());

        public SideVenue {
            if (exchange == null || segment == null) {
                throw new IllegalArgumentException("A side venue needs its exchange and segment; pass Optional.empty()"
                        + " for one not recorded");
            }
        }
    }

    public CapitalGainsInput {
        if (buckets == null) {
            throw new IllegalArgumentException(
                    "CapitalGainsInput buckets may not be null; pass an empty list for a taxpayer with"
                            + " no capital gains");
        }
        if (asOf == null) {
            throw new IllegalArgumentException(
                    "CapitalGainsInput must carry an asOf; without it a pinned summary cannot be"
                            + " compared against a newer one (F4.1)");
        }
        if (portfolioComputationRef == null || portfolioComputationRef.isBlank()) {
            throw new IllegalArgumentException(
                    "CapitalGainsInput must carry the portfolio's computation reference, so a"
                            + " pinned figure can be traced to what produced it");
        }
        buckets = List.copyOf(buckets);
        valuationsByBucket = valuationsByBucket == null ? Map.of() : Map.copyOf(valuationsByBucket);
        giftsMade = giftsMade == null ? List.of() : List.copyOf(giftsMade);
        intradayTrades = intradayTrades == null ? List.of() : List.copyOf(intradayTrades);
        int bucketCount = buckets.size();
        if (valuationsByBucket.keySet().stream().anyMatch(index -> index < 0 || index >= bucketCount)) {
            throw new IllegalArgumentException("Instrument valuations name a capital-gains bucket outside this input");
        }
    }

    /** These gains with the intraday trades of the same holder and year beside them. */
    public CapitalGainsInput withIntradayTrades(List<IntradayTrade> trades) {
        return new CapitalGainsInput(buckets, asOf, portfolioComputationRef, valuationsByBucket, giftsMade, trades);
    }

    /** No capital gains at all, pinned to a run that found none. */
    public static CapitalGainsInput none(Instant asOf, String portfolioComputationRef) {
        return new CapitalGainsInput(List.of(), asOf, portfolioComputationRef);
    }
}
