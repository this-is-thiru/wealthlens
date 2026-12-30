package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.portfolio.holding.dto.OpenLot;
import com.thiru.wealthlens.portfolio.holding.service.OpenLotsService;
import com.thiru.wealthlens.portfolio.instrument.dto.FundShares;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentLabel;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentFundSharesService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.CapitalGainsInput;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.portfolio.CapitalGainsAdapter;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileService;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfile;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads the lots a holder still holds and the term each would have if sold on a date, through the engine's own rows
 * (W-262): no law here, and no gain computed. The one reader of a held lot's term, which the capital-gains view uses too.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class HeldAssetsViewService {

    /** The refusal for a profile that takes none of the account's trades (W-485). */
    /** The venues a gold bond's two routes are read at: the rows read a sale on NSE and on BSE alike (CG-TERM-GOLD-BOND-LISTED). */
    private static final String AN_EXCHANGE = "NSE";
    private static final String OFF_EXCHANGE = "OFF_EXCHANGE";

    private final TaxProfileService taxProfileService;
    private final EngineInputsAssembler assembler;
    private final OpenLotsService openLotsService;
    private final HeldTradeService heldTradeService;
    private final TaxCalculator taxCalculator;
    private final TaxLaw taxLaw;
    private final InstrumentFundSharesService instrumentFundSharesService;
    private final InstrumentService instrumentService;
    private final Clock clock;

    /**
     * @param asOf the date the lots are read on; today where none is given
     * @param term the one term to list; every lot, with or without a term, where none is given
     * @throws BadRequestException unless this profile is the account's and takes trades of its portfolio (W-485), or while a trade is held for the
     *                             owner's answer (W-440e3)
     * @throws IllegalArgumentException where no rule pack ships for the year {@code asOf} falls in
     */
    public HeldAssetsView view(String email, String profileId, Optional<LocalDate> asOf, Optional<CapitalGainsInput.Term> term) {
        TaxpayerProfile profile = taxProfileService.owned(email, profileId);
        TradeHolder holder = profile.tradeHolder().orElseThrow(TradesTakenRefusal::noHolder);
        heldTradeService.requireNoneOpen(UserMail.from(email), "reading the held lots' terms");
        LocalDate readOn = asOf.orElseGet(() -> LocalDate.now(clock));
        List<HeldAssetsView.Lot> all = lots(email, profile, holder, readOn);
        List<HeldAssetsView.Lot> listed = term.map(asked -> all.stream().filter(lot -> asked.name().equals(lot.term())).toList())
                .orElse(all);
        Set<String> stocks = new LinkedHashSet<>(listed.stream().map(HeldAssetsView.Lot::stockCode).toList());
        return new HeldAssetsView(readOn, listed, stocks.stream().map(stock -> total(stock, all)).toList());
    }

    /**
     * Every lot of {@code holder}'s with something still held, read as if sold on {@code soldOn}. The date's year and regime are the
     * request's, not a lot's, so a year no pack ships for refuses the request rather than becoming each lot's note (W-263).
     */
    List<HeldAssetsView.Lot> lots(String email, TaxpayerProfile profile, TradeHolder holder, LocalDate soldOn) {
        TaxYearId year = TaxYearId.containing(soldOn);
        RegimeCode regime = taxLaw.defaultRegime(year);
        List<OpenLot> held = openLotsService.openLots(email, holder);
        OnFile onFile = onFile(profile, held);
        return held.stream().map(lot -> lot(onFile, lot, soldOn, year, regime)).toList();
    }

    /** Read once for all the lots: a query for each lot took a minute and a half on a holder of 344 (W-685). */
    private OnFile onFile(TaxpayerProfile profile, List<OpenLot> held) {
        Set<String> stocks = held.stream().map(OpenLot::stockCode).collect(Collectors.toSet());
        return new OnFile(assembler.onFile(profile), instrumentService.labelsOf(stocks), instrumentFundSharesService.sharesByYear(stocks));
    }

    private HeldAssetsView.Lot lot(OnFile onFile, OpenLot lot, LocalDate soldOn, TaxYearId year, RegimeCode regime) {
        WhatIf sale = new WhatIf(onFile, lot, soldOn, year, regime, lot.exchangeName());
        HeldAssetsView.SaleRoutes routes = lot.assetType() == AssetType.GOLD_BOND
                ? new HeldAssetsView.SaleRoutes(routeTerm(read(sale.soldAt(AN_EXCHANGE))), routeTerm(read(sale.soldAt(OFF_EXCHANGE))))
                : null;
        return described(lot, onFile.labels().get(lot.stockCode()), read(sale), routes);
    }

    private Reading read(WhatIf sale) {
        try {
            return turningOf(sale, termIfSold(sale));
        } catch (FactsNotRegistered e) {
            return new Reading(null, null, new Note(e.reason, e.getMessage()), null);
        } catch (IllegalArgumentException e) {
            return new Reading(null, null, new Note(HeldLotNoteReason.OTHER, e.getMessage()), null);
        }
    }

    /** When the lot turns long-term: never, where the row deems it short-term whatever its holding (W-437a2). */
    private Reading turningOf(WhatIf sale, TermRead read) {
        TaxCalculator.HeldTerm term = read.term();
        if (term.longTermFrom().isEmpty()) {
            return new Reading(term, null, new Note(HeldLotNoteReason.ALWAYS_SHORT_TERM,
                    "Short-term however long it is held: " + term.row() + " deems it so"), read.estimatedFromYear());
        }
        LocalDate longTermFrom = term.longTermFrom().get();
        return longTermFrom.isAfter(sale.year().endsOn()) ? decidedLater(sale, read, longTermFrom)
                : new Reading(term, longTermFrom, null, read.estimatedFromYear());
    }

    /**
     * The turning date where it falls after the year read: that later year's row decides it, so the date is read from
     * that row, and where no pack ships for the year no date is given (D-533 C1a).
     */
    private Reading decidedLater(WhatIf sale, TermRead read, LocalDate candidate) {
        TaxYearId later = TaxYearId.containing(candidate);
        if (taxLaw.packVersions(later).isEmpty()) {
            return new Reading(read.term(), null, new Note(HeldLotNoteReason.LATER_YEAR_HAS_NO_RULES,
                    "TY " + later.label() + " decides when this lot turns long-term and no rule pack ships for it"), read.estimatedFromYear());
        }
        TermRead laterRead = termIfSold(sale.soldIn(candidate, later, taxLaw.defaultRegime(later)));
        String estimatedFromYear = read.estimatedFromYear() == null ? laterRead.estimatedFromYear() : read.estimatedFromYear();
        return laterRead.term().longTermFrom().map(date -> new Reading(read.term(), date, null, estimatedFromYear))
                .orElseGet(() -> new Reading(read.term(), null, new Note(HeldLotNoteReason.ALWAYS_SHORT_TERM, "TY " + later.label()
                        + " deems this lot short-term however long it is held (" + laterRead.term().row() + ")"), estimatedFromYear));
    }

    private TermRead termIfSold(WhatIf sale) {
        OpenLot lot = sale.lot();
        Optional<InstrumentKind> kind = Optional.ofNullable(sale.onFile().labels().get(lot.stockCode())).map(InstrumentLabel::kind);
        Counts counts = countsOf(sale, kind);
        CapitalGainsInput.BucketFacts facts = new CapitalGainsInput.BucketFacts(CapitalGainsAdapter.assetCodeOf(lot.assetType(), kind), "UNKNOWN", "UNKNOWN",
                "PURCHASE", Optional.empty(), lot.acquiredOn(), sale.soldOn(), CapitalGainsInput.SideVenue.UNRECORDED,
                new CapitalGainsInput.SideVenue(sale.exchange(), Optional.empty()), counts.byFact(),
                Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        CapitalGainsInput gains = CapitalGainsInput.none(sale.soldOn().atStartOfDay(ZoneOffset.UTC).toInstant(), "held-lot-what-if");
        return new TermRead(taxCalculator.termIfSold(
                assembler.forCapitalGains(sale.onFile().person(), sale.year(), sale.regime(), sale.soldOn(), gains), facts), counts.estimatedFromYear());
    }

    /**
     * A bond lot's registered facts, or a fund lot's holdings shares for the year read (W-437a, D-1073); refused, as the lot's note,
     * where the owner has not registered them. None for any other asset.
     */
    private Counts countsOf(WhatIf sale, Optional<InstrumentKind> kind) {
        OpenLot lot = sale.lot();
        if (lot.assetType() == AssetType.BOND) {
            return new Counts(instrumentService.bondFactsOf(lot.stockCode()).map(CapitalGainsAdapter::countsOf)
                    .orElseThrow(() -> new FactsNotRegistered(HeldLotNoteReason.BOND_FACTS_NOT_REGISTERED, "The bond " + lot.stockCode() + "'s facts are not"
                            + " registered, so whether it is listed or a market-linked debenture is unknown")), null);
        }
        boolean fund = lot.assetType() == AssetType.MUTUAL_FUND || kind.equals(Optional.of(InstrumentKind.EXCHANGE_TRADED_FUND));
        return fund ? fundCountsOf(sale) : new Counts(Map.of(), null);
    }

    /**
     * A year's shares are an average known only once it has ended, so a held unit is read on the year before's, saying so, until the
     * year's own are registered (W-650a). Only this what-if estimates: a sold unit's tax waits for its own year's shares.
     */
    private static Counts fundCountsOf(WhatIf sale) {
        String fund = sale.lot().stockCode();
        Map<FinancialYear, FundShares> registered = sale.onFile().fundShares().getOrDefault(fund, Map.of());
        FinancialYear year = new FinancialYear(sale.year().startYear());
        if (registered.containsKey(year)) {
            return new Counts(CapitalGainsAdapter.countsOf(registered.get(year)), null);
        }
        FinancialYear before = new FinancialYear(year.startYear() - 1);
        return Optional.ofNullable(registered.get(before))
                .map(shares -> new Counts(CapitalGainsAdapter.countsOf(shares), before.label()))
                .orElseThrow(() -> new FactsNotRegistered(HeldLotNoteReason.FUND_SHARES_NOT_REGISTERED, "The fund " + fund + "'s holdings shares for " + year.label()
                        + " are not registered, nor are " + before.label() + "'s to estimate from, so whether its units are"
                        + " equity-oriented or a Specified Mutual Fund's is unknown"));
    }

    private static HeldAssetsView.Lot described(OpenLot lot, InstrumentLabel label, Reading reading, HeldAssetsView.SaleRoutes routes) {
        String broker = lot.brokerName().map(Enum::name).orElse(null);
        HeldAssetsView.RouteTerm read = routeTerm(reading);
        return new HeldAssetsView.Lot(lot.stockCode(), broker, lot.holderName().orElse(null), lot.quantity(), lot.acquiredOn(),
                read.term(), read.termRow(), read.monthsRead(), read.longTermFrom(), read.note(), read.noteReason(),
                reading.estimatedFromYear(), routes, label == null ? null : label.name(), label == null ? null : label.kind());
    }

    private static HeldAssetsView.RouteTerm routeTerm(Reading reading) {
        Optional<TaxCalculator.HeldTerm> term = Optional.ofNullable(reading.term());
        return new HeldAssetsView.RouteTerm(term.map(TaxCalculator.HeldTerm::term).orElse(null),
                term.map(TaxCalculator.HeldTerm::row).orElse(null), term.flatMap(TaxCalculator.HeldTerm::months).orElse(null),
                reading.longTermFrom(), reading.note() == null ? null : reading.note().says(),
                reading.note() == null ? null : reading.note().reason());
    }

    private static HeldAssetsView.StockTotal total(String stock, List<HeldAssetsView.Lot> all) {
        List<HeldAssetsView.Lot> ofStock = all.stream().filter(lot -> stock.equals(lot.stockCode())).toList();
        return new HeldAssetsView.StockTotal(stock, quantity(ofStock, CapitalGainsInput.Term.LONG_TERM.name()),
                quantity(ofStock, CapitalGainsInput.Term.SHORT_TERM.name()), quantity(ofStock, null),
                ofStock.getFirst().stockName(), ofStock.getFirst().instrumentKind());
    }

    private static double quantity(List<HeldAssetsView.Lot> lots, String term) {
        return lots.stream().filter(lot -> Objects.equals(term, lot.term())).mapToDouble(HeldAssetsView.Lot::quantity).sum();
    }

    /** What every lot is read with: the person, what each stock is, and each fund's shares by year. */
    private record OnFile(EngineInputsAssembler.PersonOnFile person, Map<String, InstrumentLabel> labels,
            Map<String, Map<FinancialYear, FundShares>> fundShares) {
    }

    /** One lot as if sold on a date, at an exchange where one is named. */
    private record WhatIf(OnFile onFile, OpenLot lot, LocalDate soldOn, TaxYearId year, RegimeCode regime,
            Optional<String> exchange) {

        WhatIf soldAt(String otherExchange) {
            return new WhatIf(onFile, lot, soldOn, year, regime, Optional.of(otherExchange));
        }

        WhatIf soldIn(LocalDate laterDate, TaxYearId laterYear, RegimeCode laterRegime) {
            return new WhatIf(onFile, lot, laterDate, laterYear, laterRegime, exchange);
        }
    }

    /** The counted facts a term is read from, and the earlier year they came from where they are an estimate. */
    private record Counts(Map<String, Long> byFact, String estimatedFromYear) {
    }

    private record TermRead(TaxCalculator.HeldTerm term, String estimatedFromYear) {
    }

    /** The term, when the lot turns long-term, and why either is not given. */
    private record Reading(TaxCalculator.HeldTerm term, LocalDate longTermFrom, Note note, String estimatedFromYear) {
    }

    private record Note(HeldLotNoteReason reason, String says) {
    }

    /** A lot whose term turns on a fact nobody has registered. */
    private static final class FactsNotRegistered extends IllegalArgumentException {

        private final HeldLotNoteReason reason;

        private FactsNotRegistered(HeldLotNoteReason reason, String message) {
            super(message);
            this.reason = reason;
        }
    }
}
