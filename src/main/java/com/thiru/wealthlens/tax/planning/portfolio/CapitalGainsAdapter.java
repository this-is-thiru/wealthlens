package com.thiru.wealthlens.tax.planning.portfolio;

import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.GiftRelationship;
import com.thiru.wealthlens.portfolio.instrument.dto.BondFacts;
import com.thiru.wealthlens.portfolio.instrument.dto.FundShares;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.PropertyKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsAmounts;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsBucket;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsSales;
import com.thiru.wealthlens.portfolio.profitloss.dto.CapitalGainsSummary;
import com.thiru.wealthlens.portfolio.profitloss.dto.SideCharges;
import com.thiru.wealthlens.portfolio.profitloss.dto.SoldStock;
import com.thiru.wealthlens.portfolio.profitloss.service.CapitalGainsSummaryService;
import com.thiru.wealthlens.portfolio.trade.dto.SaleValuations;
import com.thiru.wealthlens.portfolio.trade.dto.SaleWithoutFacts;
import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.trade.dto.TradeVenue;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.BucketFacts;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Charge;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.ChargeSide;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.GiftMade;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.InstrumentValues;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.SideVenue;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput.Valuation;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.engine.rules.money.Money;
import com.thiru.wealthlens.tax.planning.workspace.ComputationRefusal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiPredicate;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Turns {@code portfolio}'s capital-gains read-model into the engine's {@link CapitalGainsInput} ({@code 13-edge-cases.md}
 * R-10; {@code 07-architecture.md} X1.3; D-241).
 *
 * <p>It carries the facts the term and the special-rate provisions turn on — the asset, STT on the buy and the sale,
 * where each side was traded, how and when the lot was acquired and when it was sold — as {@code portfolio} recorded
 * them. Whether a bucket is short-term or long-term (1961 s.2(42A); 2025 s.2(101); D-305) and which part of the head it
 * falls in (S2 ss.196–198; 1961 ss.111A, 112, 112A; S.O. 5054(E); D-289) are the rule data's, not this class's;
 * {@code portfolio}'s own classification is not read: whether the head takes a bucket at all — not a speculative
 * transaction, a derivative or a deposit's interest — is the engine's rows' too (W-160a, D-363).
 *
 * <p>It carries the amounts the gain is computed from — the consideration, the cost and every charge on each side by
 * its catalogue code, the user-entered misc charge as {@code MISC} — and no gain: which charges reduce it is the rule
 * data's ({@code RS-CG-CHARGE}; 2025 s.72; 1961 s.48; W-162a, D-375).
 *
 * <p>Nothing is defaulted. Brought-forward losses are the tax ledger's (S2 s.111), not {@code portfolio}'s, so none arrive here.
 */
@Component
@RequiredArgsConstructor
public class CapitalGainsAdapter {

    /** The code a user-entered charge reaches the engine under; the charge catalogue holds no such code. */
    static final String MISC = "MISC";

    /** The item facts a fund's holdings shares reach the rule data under, each in basis points (W-437a, D-1073). */
    static final String FUND_LISTED_EQUITY = "capitalgains.fund.equity.listed";
    static final String FUND_DEBT_AND_MONEY_MARKET = "capitalgains.fund.debt";
    static final String FUND_EXCHANGE_TRADED_FUND_UNITS = "capitalgains.fund.etf.units";
    static final String FUND_EXCHANGE_TRADED_FUND_EQUITY = "capitalgains.fund.etf.equity.listed";
    static final String FUND_DEBT_FUND_UNITS = "capitalgains.fund.debtfund.units";

    /** The item facts a bond's registered facts reach the rule data under, each 1 for yes and 0 for no (W-437c, D-1088). */
    static final String BOND_LISTED = "capitalgains.bond.listed";
    static final String BOND_MARKET_LINKED = "capitalgains.bond.marketlinked";

    /** The item fact a land/building sale reaches the rule data under: 0 for non-residential, 1 for residential/unknown (W-088i4). */
    static final String PROPERTY_RESIDENTIAL = "capitalgains.property.residential";

    /** The {@code capitalgains.asset} code of a business trust's unit (REIT or InvIT; W-600, D-1501). */
    private static final String BUSINESS_TRUST = "BUSINESS_TRUST";

    private final CapitalGainsSummaryService capitalGainsSummaryService;
    private final HeldTradeService heldTradeService;
    private final InstrumentService instrumentService;
    private final TaxLaw taxLaw;

    /**
     * The capital gains of {@code email}'s trades that {@code holder} takes (W-485) for {@code year}, pinned to the summary they were read from; refused while a trade is held
     * for the owner's answer, since a held buy or sale would change the gains of this year or a later one (W-440e3, D-1063 C16), and
     * while a sale lacks a registered fact its tax turns on, since a tax without it would be short of that sale (W-650a).
     */
    public CapitalGainsInput inputFor(String email, TradeHolder holder, TaxYearId year) {
        PortfolioGains gains = gainsFor(email, holder, year);
        if (!gains.salesWithoutFacts().isEmpty()) {
            SaleWithoutFacts sale = gains.salesWithoutFacts().getFirst();
            throw ComputationRefusal.of(sale, Optional.ofNullable(sale.stockCode())
                    .map(code -> instrumentService.namesOf(Set.of(code)).get(code)).or(sale::stockName));
        }
        return gains.input();
    }

    /** The gains that can be read and the sales that cannot yet; a tax reads them through {@link #inputFor}, which refuses the second. */
    PortfolioGains gainsFor(String email, TradeHolder holder, TaxYearId year) {
        requireNoneHeld(email);
        return gainsOf(capitalGainsSummaryService.summaryFor(email, new FinancialYear(year.startYear()).label(), holder,
                giversIncome(year)));
    }

    /** {@link #gainsFor} with each sale apart and named, for showing a year. */
    public PortfolioSales salesFor(String email, TradeHolder holder, TaxYearId year) {
        requireNoneHeld(email);
        CapitalGainsSales sales = capitalGainsSummaryService.salesFor(email, new FinancialYear(year.startYear()).label(), holder,
                giversIncome(year));
        List<CapitalGainsBucket> buckets = sales.summary().buckets();
        List<SoldStock> sold = IntStream.range(0, buckets.size()).filter(index -> !isNil(buckets.get(index).amounts()))
                .mapToObj(sales.sold()::get).toList();
        return new PortfolioSales(gainsOf(sales.summary()), sold);
    }

    /** The year's sales of shares {@code holder} gave to, or was given by, another account holder, each with whose income it counts as (W-968). */
    public List<GiftedSaleIncome> giftedSalesFor(String email, TradeHolder holder, TaxYearId year) {
        BiPredicate<GiftRelationship, LocalDate> giversIncome = giversIncome(year);
        return capitalGainsSummaryService.giftedSalesFor(email, new FinancialYear(year.startYear()).label(), holder).stream()
                .map(sale -> GiftedSaleIncome.of(sale, sale.relationship().filter(relation -> giversIncome.test(relation, sale.givenOn())).isPresent()))
                .toList();
    }

    private BiPredicate<GiftRelationship, LocalDate> giversIncome(TaxYearId year) {
        return (relation, givenOn) -> taxLaw.isGiversIncome(year, relation.name(), givenOn);
    }

    private void requireNoneHeld(String email) {
        heldTradeService.requireNoneOpen(UserMail.from(email), "computing tax on the portfolio's capital gains");
    }

    private static PortfolioGains gainsOf(CapitalGainsSummary summary) {
        List<CapitalGainsInput.Bucket> buckets = new ArrayList<>();
        Map<Integer, InstrumentValues> values = new TreeMap<>();
        for (int index = 0; index < summary.buckets().size(); index++) {
            CapitalGainsBucket bucket = summary.buckets().get(index);
            if (!isNil(bucket.amounts())) {
                SaleValuations facts = summary.valuationsByBucket().get(index);
                if (facts != null) {
                    values.put(buckets.size(), instrumentValues(facts));
                }
                buckets.add(engineBucket(bucket));
            }
        }
        List<GiftMade> giftsMade = summary.giftsMade().stream()
                .map(gift -> new GiftMade(gift.assetType().name(), gift.acquisitionMode().name(),
                        gift.quantity(), gift.givenOn()))
                .toList();
        return new PortfolioGains(new CapitalGainsInput(buckets, summary.asOf(), summary.portfolioComputationRef(), values, giftsMade),
                summary.salesWithoutFacts());
    }

    /** A year's gains as the engine takes them, and the sales left out of them for want of a registered fact. */
    public record PortfolioGains(CapitalGainsInput input, List<SaleWithoutFacts> salesWithoutFacts) {
    }

    /**
     * A year's gains sale by sale.
     *
     * @param sold what each bucket of the input sold, in the same order
     */
    public record PortfolioSales(PortfolioGains gains, List<SoldStock> sold) {
    }

    private static InstrumentValues instrumentValues(SaleValuations facts) {
        List<Valuation> values = new ArrayList<>();
        List<LocalDate> nilValues = new ArrayList<>();
        for (SaleValuations.Observation obs : facts.observations()) {
            Money amount = Money.ofExact(obs.valueRupees());
            if (amount.isGreaterThan(Money.ZERO)) {
                values.add(new Valuation(obs.valuedOn(), amount, Optional.empty(), obs.exchange(), obs.quotedOn()));
            } else {
                nilValues.add(obs.valuedOn());
            }
        }
        return new InstrumentValues(facts.stockCodes(), values, facts.unavailable(), nilValues, facts.notListedOn(),
                facts.offer().map(offer -> new CapitalGainsInput.OfferForSale(offer.transferredOn(), offer.listedOn(),
                        offer.exchange(), Money.ofExact(offer.valueRupees()))),
                facts.choice().map(choice -> new CapitalGainsInput.ShareChoice(choice.acquiredOn(), choice.receivedOn(),
                        choice.valuedOn(), choice.valueRupees().map(Money::ofExact))));
    }

    private static boolean isNil(CapitalGainsAmounts amounts) {
        return amounts.considerationRupees() == 0 && amounts.costRupees() == 0 && isNil(amounts.acquisition())
                && isNil(amounts.transfer());
    }

    private static boolean isNil(SideCharges side) {
        return side.miscRupees() == 0 && side.rupeesByCode().values().stream().allMatch(rupees -> rupees == 0);
    }

    /** The bucket as the engine reads it; portfolio's own term is not passed — the engine decides it (D-305). */
    private static CapitalGainsInput.Bucket engineBucket(CapitalGainsBucket bucket) {
        BucketFacts facts = new BucketFacts(assetCodeOf(bucket.assetType(), bucket.instrumentKind()), bucket.sttOnAcquisition().name(),
                bucket.sttOnTransfer().name(), bucket.acquisition().mode().name(),
                bucket.acquisition().corporateAction().map(Enum::name), bucket.acquiredOn(), bucket.transferredOn(),
                sideVenueOf(bucket.acquisitionVenue()), sideVenueOf(bucket.transferVenue()),
                countsOf(bucket), bucket.maturesOn(), bucket.disposalCorporateAction().map(Enum::name),
                dateBoundOf(bucket.acquiredOnBound()), bucket.previousOwnerAcquisition().name());
        CapitalGainsAmounts amounts = bucket.amounts();
        List<Charge> charges = new ArrayList<>(chargesOf(ChargeSide.ACQUISITION, amounts.acquisition()));
        charges.addAll(chargesOf(ChargeSide.TRANSFER, amounts.transfer()));
        return new CapitalGainsInput.Bucket(MoneyBridge.fromTMoney(amounts.considerationRupees()),
                MoneyBridge.fromTMoney(amounts.costRupees()), charges, facts,
                bucket.stampDutyValueRupees().map(MoneyBridge::fromTMoney), agreementOf(bucket), improvementsOf(bucket),
                valuationOf(bucket), previousOwnerOf(bucket),
                Optional.empty(), bucket.taxedOnReceiptRupees().map(MoneyBridge::fromTMoney));
    }

    /**
     * The {@code capitalgains.asset} code of what was sold or is held: an exchange-traded fund's unit is a fund's and a REIT's or an InvIT's a
     * business trust's, though each is traded, charged and stored as a share (W-650h). What a law makes of either is the rule data's.
     */
    public static String assetCodeOf(AssetType assetType, Optional<InstrumentKind> kind) {
        return kind.map(known -> switch (known) {
            case EXCHANGE_TRADED_FUND, MUTUAL_FUND -> AssetType.MUTUAL_FUND.name();
            case REIT, INVIT -> BUSINESS_TRUST;
            case COMPANY_SHARE, BOND, GOLD_BOND -> known.assetType().name();
        }).orElse(assetType.name());
    }

    private static CapitalGainsInput.DateBound dateBoundOf(AcquisitionDateBound bound) {
        return switch (bound) {
            case EXACT -> CapitalGainsInput.DateBound.EXACT;
            case ON_OR_BEFORE -> CapitalGainsInput.DateBound.ON_OR_BEFORE;
        };
    }

    /**
     * A land sale's previous owner as entered, their expenses as acquisition-side charges by code and their cost or, where
     * it cannot be ascertained, their value; whether the seller's mode takes them is the rule data's (W-226, W-453a).
     */
    private static Optional<CapitalGainsInput.PreviousOwner> previousOwnerOf(CapitalGainsBucket bucket) {
        return bucket.previousOwner().map(owner -> new CapitalGainsInput.PreviousOwner(owner.acquiredOn(),
                Optional.ofNullable(owner.costRupees()).map(MoneyBridge::fromTMoney),
                Optional.ofNullable(owner.fairMarketValueRupees()).map(MoneyBridge::fromTMoney),
                owner.acquisitionExpenses().entrySet().stream()
                        .map(expense -> new Charge(ChargeSide.ACQUISITION, expense.getKey(),
                                MoneyBridge.fromTMoney(expense.getValue())))
                        .toList(),
                owner.improvements().stream()
                        .map(improvement -> new CapitalGainsInput.Improvement(improvement.improvedOn(),
                                MoneyBridge.fromTMoney(improvement.costRupees())))
                        .toList()));
    }

    /** A land sale's agreement as entered, each mode by its name; whether its value is taken is the rule data's (W-088g6b). */
    private static Optional<CapitalGainsInput.Agreement> agreementOf(CapitalGainsBucket bucket) {
        return bucket.agreement().map(agreement -> new CapitalGainsInput.Agreement(agreement.agreedOn(),
                MoneyBridge.fromTMoney(agreement.stampDutyValueRupees()),
                agreement.payments().stream()
                        .map(payment -> new CapitalGainsInput.Payment(payment.paidOn(),
                                MoneyBridge.fromTMoney(payment.rupees()), payment.mode().name()))
                        .toList()));
    }

    /** A land sale's valuation as entered; whether it is taken as the cost is the rule data's (W-088g8). */
    private static Optional<CapitalGainsInput.Valuation> valuationOf(CapitalGainsBucket bucket) {
        return bucket.valuation().map(valuation -> new CapitalGainsInput.Valuation(valuation.valuedOn(),
                MoneyBridge.fromTMoney(valuation.fairMarketValueRupees()),
                Optional.ofNullable(valuation.stampDutyValueRupees()).map(MoneyBridge::fromTMoney)));
    }

    /** A land sale's improvements as entered; whether each is a cost of improvement is the rule data's (W-088g7). */
    private static List<CapitalGainsInput.Improvement> improvementsOf(CapitalGainsBucket bucket) {
        return bucket.improvements().stream()
                .map(improvement -> new CapitalGainsInput.Improvement(improvement.improvedOn(),
                        MoneyBridge.fromTMoney(improvement.costRupees())))
                .toList();
    }

    /** Every code the side recorded, a nil one too, since a code is a fact; the misc charge where there is one. */
    static List<Charge> chargesOf(ChargeSide side, SideCharges charges) {
        List<Charge> out = new ArrayList<>();
        charges.rupeesByCode().forEach((code, rupees) -> out.add(new Charge(side, code, MoneyBridge.fromTMoney(rupees))));
        if (charges.miscRupees() != 0) {
            out.add(new Charge(side, MISC, MoneyBridge.fromTMoney(charges.miscRupees())));
        }
        return out;
    }

    /**
     * A fund's shares as the facts the term and rate rows compare with the law's thresholds; no class is decided here. Also what
     * a held fund lot's term is read from ({@code HeldAssetsViewService}).
     */
    public static Map<String, Long> countsOf(FundShares shares) {
        return Map.of(FUND_LISTED_EQUITY, (long) shares.listedEquityBasisPoints(),
                FUND_DEBT_AND_MONEY_MARKET, (long) shares.debtAndMoneyMarketBasisPoints(),
                FUND_EXCHANGE_TRADED_FUND_UNITS, (long) shares.exchangeTradedFundUnitsBasisPoints(),
                FUND_EXCHANGE_TRADED_FUND_EQUITY, (long) shares.exchangeTradedFundEquityBasisPoints(),
                FUND_DEBT_FUND_UNITS, (long) shares.debtFundUnitsBasisPoints());
    }

    /** A bucket's counted facts: a fund's shares, a bond's facts, or a property's residential flag; none for any other asset. */
    private static Map<String, Long> countsOf(CapitalGainsBucket bucket) {
        if (bucket.assetType() == AssetType.LAND_OR_BUILDING) {
            boolean nonResidential = bucket.propertyKind().map(kind -> kind == PropertyKind.OTHER_LAND_OR_BUILDING)
                    .orElse(false);
            return Map.of(PROPERTY_RESIDENTIAL, nonResidential ? 0L : 1L);
        }
        return bucket.fundShares().map(CapitalGainsAdapter::countsOf)
                .or(() -> bucket.bondFacts().map(CapitalGainsAdapter::countsOf)).orElse(Map.of());
    }

    /**
     * A bond's facts as the facts the term rows read; no term is decided here. Also what a held bond lot's term is read from
     * ({@code HeldAssetsViewService}).
     */
    public static Map<String, Long> countsOf(BondFacts facts) {
        return Map.of(BOND_LISTED, facts.listed() ? 1L : 0L, BOND_MARKET_LINKED, facts.marketLinked() ? 1L : 0L);
    }

    private static SideVenue sideVenueOf(TradeVenue venue) {
        return new SideVenue(venue.exchange(), venue.segment().map(Enum::name));
    }
}
