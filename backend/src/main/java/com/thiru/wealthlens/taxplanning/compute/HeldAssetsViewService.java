package com.thiru.wealthlens.taxplanning.compute;

import com.thiru.wealthlens.portfolio.dto.TradeHolder;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.service.AccountHolders;
import com.thiru.wealthlens.portfolio.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.service.InstrumentBondFactsService;
import com.thiru.wealthlens.portfolio.service.InstrumentFundSharesService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import com.thiru.wealthlens.taxengine.api.TaxCalculator;
import com.thiru.wealthlens.taxengine.api.TaxLaw;
import com.thiru.wealthlens.taxengine.input.CapitalGainsInput;
import com.thiru.wealthlens.taxengine.rules.id.RegimeCode;
import com.thiru.wealthlens.taxengine.rules.id.TaxYearId;
import com.thiru.wealthlens.taxplanning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.taxplanning.portfolio.CapitalGainsAdapter;
import com.thiru.wealthlens.taxplanning.profile.TaxProfileService;
import com.thiru.wealthlens.taxplanning.profile.TaxpayerProfile;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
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
    static final String TAKES_NO_TRADES = "This profile names no account holder; name one of GET /api/v1/me/portfolio/account-holders";

    private final TaxProfileService taxProfileService;
    private final EngineInputsAssembler assembler;
    private final PortfolioRepository portfolioRepository;
    private final AccountHolders accountHolders;
    private final HeldTradeService heldTradeService;
    private final TaxCalculator taxCalculator;
    private final TaxLaw taxLaw;
    private final InstrumentFundSharesService instrumentFundSharesService;
    private final InstrumentBondFactsService instrumentBondFactsService;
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
        TradeHolder holder = profile.tradeHolder().orElseThrow(() -> new BadRequestException(TAKES_NO_TRADES));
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
        List<AssetEntity> held = portfolioRepository.findByEmail(email).stream()
                .filter(lot -> lot.getQuantity() != null && lot.getQuantity() > 0)
                .filter(lot -> holder.includes(lot.getAccountHolderId())).toList();
        Map<String, String> names = accountHolders.names(held.stream().map(AssetEntity::getAccountHolderId).toList());
        return held.stream().map(lot -> lot(profile, lot, names.get(lot.getAccountHolderId()), soldOn, year, regime)).toList();
    }

    private HeldAssetsView.Lot lot(TaxpayerProfile profile, AssetEntity lot, String holderName, LocalDate soldOn, TaxYearId year,
            RegimeCode regime) {
        try {
            TaxCalculator.HeldTerm term = termIfSold(profile, lot, soldOn, year, regime);
            return described(lot, holderName, term, turningOf(profile, lot, term, year));
        } catch (IllegalArgumentException e) {
            return described(lot, holderName, null, new Turning(null, e.getMessage()));
        }
    }

    /** When the lot turns long-term: never, where the row deems it short-term whatever its holding (W-437a2). */
    private Turning turningOf(TaxpayerProfile profile, AssetEntity lot, TaxCalculator.HeldTerm term, TaxYearId year) {
        if (term.longTermFrom().isEmpty()) {
            return new Turning(null, "Short-term however long it is held: " + term.row() + " deems it so");
        }
        LocalDate longTermFrom = term.longTermFrom().get();
        return longTermFrom.isAfter(year.endsOn()) ? decidedLater(profile, lot, longTermFrom) : new Turning(longTermFrom, null);
    }

    /**
     * The turning date where it falls after the year read: that later year's row decides it, so the date is read from
     * that row, and where no pack ships for the year no date is given (D-533 C1a).
     */
    private Turning decidedLater(TaxpayerProfile profile, AssetEntity lot, LocalDate candidate) {
        TaxYearId later = TaxYearId.containing(candidate);
        if (taxLaw.packVersions(later).isEmpty()) {
            return new Turning(null, "TY " + later.label() + " decides when this lot turns long-term and no rule pack ships for it");
        }
        TaxCalculator.HeldTerm laterTerm = termIfSold(profile, lot, candidate, later, taxLaw.defaultRegime(later));
        return laterTerm.longTermFrom().map(date -> new Turning(date, null)).orElseGet(() -> new Turning(null,
                "TY " + later.label() + " deems this lot short-term however long it is held (" + laterTerm.row() + ")"));
    }

    private TaxCalculator.HeldTerm termIfSold(TaxpayerProfile profile, AssetEntity lot, LocalDate soldOn, TaxYearId year,
            RegimeCode regime) {
        CapitalGainsInput.BucketFacts facts = new CapitalGainsInput.BucketFacts(lot.getAssetType().name(), "UNKNOWN", "UNKNOWN",
                "PURCHASE", Optional.empty(), lot.getTransactionDate(), soldOn, CapitalGainsInput.SideVenue.UNRECORDED,
                new CapitalGainsInput.SideVenue(Optional.ofNullable(lot.getExchangeName()), Optional.empty()), countsOf(lot, year),
                Optional.empty(), Optional.empty(), CapitalGainsInput.DateBound.EXACT, "UNSTATED");
        CapitalGainsInput gains = CapitalGainsInput.none(soldOn.atStartOfDay(ZoneOffset.UTC).toInstant(), "held-lot-what-if");
        return taxCalculator.termIfSold(assembler.forCapitalGains(profile, year, regime, soldOn, gains), facts);
    }

    /**
     * A fund lot's holdings shares for the year read, which its term turns on (W-437a, D-1073); refused, as the lot's note, where
     * the owner has not registered them. None for any other asset.
     */
    private Map<String, Long> countsOf(AssetEntity lot, TaxYearId year) {
        if (lot.getAssetType() == AssetType.BOND) {
            return instrumentBondFactsService.factsFor(lot.getStockCode()).map(CapitalGainsAdapter::countsOf)
                    .orElseThrow(() -> new IllegalArgumentException("The bond " + lot.getStockCode() + "'s facts are not"
                            + " registered, so whether it is listed or a market-linked debenture is unknown"));
        }
        if (lot.getAssetType() != AssetType.MUTUAL_FUND) {
            return Map.of();
        }
        FinancialYear financialYear = new FinancialYear(year.startYear());
        return instrumentFundSharesService.sharesFor(lot.getStockCode(), financialYear).map(CapitalGainsAdapter::countsOf)
                .orElseThrow(() -> new IllegalArgumentException("The fund " + lot.getStockCode() + "'s holdings shares for "
                        + financialYear.label() + " are not registered, so whether its units are equity-oriented or a Specified"
                        + " Mutual Fund's is unknown"));
    }

    private static HeldAssetsView.Lot described(AssetEntity lot, String holderName, TaxCalculator.HeldTerm term, Turning turning) {
        String broker = lot.getBrokerName() == null ? null : lot.getBrokerName().name();
        return new HeldAssetsView.Lot(lot.getStockCode(), broker, holderName, lot.getQuantity(), lot.getTransactionDate(),
                term == null ? null : term.term(), term == null ? null : term.row(), term == null ? null : term.months().orElse(null),
                turning.longTermFrom(), turning.note());
    }

    private static HeldAssetsView.StockTotal total(String stock, List<HeldAssetsView.Lot> all) {
        List<HeldAssetsView.Lot> ofStock = all.stream().filter(lot -> stock.equals(lot.stockCode())).toList();
        return new HeldAssetsView.StockTotal(stock, quantity(ofStock, CapitalGainsInput.Term.LONG_TERM.name()),
                quantity(ofStock, CapitalGainsInput.Term.SHORT_TERM.name()), quantity(ofStock, null));
    }

    private static double quantity(List<HeldAssetsView.Lot> lots, String term) {
        return lots.stream().filter(lot -> Objects.equals(term, lot.term())).mapToDouble(HeldAssetsView.Lot::quantity).sum();
    }

    /** When a lot turns long-term, or why that is not given. */
    private record Turning(LocalDate longTermFrom, String note) {
    }
}
