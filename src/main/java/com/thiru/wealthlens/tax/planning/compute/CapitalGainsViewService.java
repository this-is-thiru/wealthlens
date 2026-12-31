package com.thiru.wealthlens.tax.planning.compute;

import com.thiru.wealthlens.portfolio.trade.dto.TradeHolder;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.engine.api.ComputedTax;
import com.thiru.wealthlens.tax.engine.api.GainsTax;
import com.thiru.wealthlens.tax.engine.api.TaxCalculator;
import com.thiru.wealthlens.tax.engine.api.TaxLaw;
import com.thiru.wealthlens.tax.engine.input.EngineInputs;
import com.thiru.wealthlens.tax.engine.rules.id.RegimeCode;
import com.thiru.wealthlens.tax.engine.rules.id.TaxYearId;
import com.thiru.wealthlens.tax.planning.assemble.EngineInputsAssembler;
import com.thiru.wealthlens.tax.planning.portfolio.CapitalGainsAdapter;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileService;
import com.thiru.wealthlens.tax.planning.profile.TaxpayerProfile;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads a holder's realised gains, and held lots' terms as if sold on a date, through the engine's own rows (W-160g): no law here.
 * A lot the rows give no term for is named rather than refusing the rest.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class CapitalGainsViewService {

    private final TaxProfileService taxProfileService;
    private final EngineInputsAssembler assembler;
    private final CapitalGainsAdapter capitalGainsAdapter;
    private final HeldAssetsViewService heldAssetsViewService;
    private final TaxCalculator taxCalculator;
    private final TaxLaw taxLaw;

    /** @throws BadRequestException unless this profile is the account's and takes trades of its portfolio (W-485) */
    public CapitalGainsView view(String email, String profileId, int taxYearStart, Optional<LocalDate> heldAsOf) {
        TaxpayerProfile profile = taxProfileService.owned(email, profileId);
        TradeHolder holder = profile.tradeHolder().orElseThrow(TradesTakenRefusal::noHolder);
        TaxYearId year = TaxYearId.of(taxYearStart);
        RegimeCode regime = taxLaw.defaultRegime(year);
        // The realised gains are the year's: nothing this view returns depends on today, so it reads on the year's last day (W-396c)
        LocalDate readOn = year.endsOn();
        CapitalGainsAdapter.PortfolioSales sales = capitalGainsAdapter.salesFor(email, holder, year);
        CapitalGainsAdapter.PortfolioGains gains = sales.gains();
        EngineInputs inputs = assembler.forCapitalGains(profile, year, regime, readOn, gains.input());
        List<ComputedTax.Bucket> read = taxCalculator.gains(inputs);
        List<RealisedSale> realised = IntStream.range(0, read.size())
                .mapToObj(index -> RealisedSale.of(sales.sold().get(index), gains.input().buckets().get(index), read.get(index))).toList();
        GainsTax tax = gains.salesWithoutFacts().isEmpty() ? taxCalculator.gainsTax(inputs).orElse(null) : null;
        List<CapitalGainsView.HeldLot> held = heldAsOf
                .map(date -> heldAssetsViewService.lots(email, profile, holder, date).stream().map(CapitalGainsViewService::heldLot).toList())
                .orElseGet(List::of);
        return new CapitalGainsView(realised, gains.salesWithoutFacts(), tax, heldAsOf.orElse(null), held,
                capitalGainsAdapter.giftedSalesFor(email, holder, year));
    }

    /** A held lot as this view has always shown it; the note is the refusal only where the rows gave no term. */
    private static CapitalGainsView.HeldLot heldLot(HeldAssetsView.Lot lot) {
        return new CapitalGainsView.HeldLot(lot.stockCode(), lot.quantity(), lot.acquiredOn(), lot.term(), lot.termRow(),
                lot.monthsRead(), lot.term() == null ? lot.note() : null, lot.term() == null ? lot.noteReason() : null,
                lot.estimatedFromYear(), lot.broker(), lot.accountHolder(), lot.stockName(), lot.instrumentKind());
    }
}
