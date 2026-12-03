package com.thiru.wealthlens.portfolio.service;
import com.thiru.wealthlens.brokercharges.dto.context.ChargeComputation;
import com.thiru.wealthlens.brokercharges.entity.model.ChargeSummaryReport;
import com.thiru.wealthlens.brokercharges.entity.model.MonthlyChargeSummary;
import com.thiru.wealthlens.brokercharges.entity.model.YearlyChargeSummary;
import com.thiru.wealthlens.portfolio.dto.ProfitAndLossResponse;
import com.thiru.wealthlens.portfolio.dto.context.BuyContext;
import com.thiru.wealthlens.portfolio.dto.context.ProfitLossContext;
import com.thiru.wealthlens.portfolio.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.ProfitAndLossEntity;
import com.thiru.wealthlens.portfolio.entity.model.FinancialReport;
import com.thiru.wealthlens.portfolio.entity.model.FortnightReport;
import com.thiru.wealthlens.portfolio.entity.model.MonthlyReport;
import com.thiru.wealthlens.portfolio.entity.model.RealisedProfits;
import com.thiru.wealthlens.portfolio.repository.ProfitAndLossRepository;
import com.thiru.wealthlens.shared.dto.enums.AccountType;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.shared.util.collection.TOptional;
import com.thiru.wealthlens.shared.util.money.TMoney;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Month;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Accumulates realised profit/loss figures per financial year. Class-level
 * @{@link Transactional} ensures save operations are atomic (PostgreSQL's transaction).
 */
@Log4j2
@RequiredArgsConstructor
@Service
@Transactional
public class ProfitAndLossService {

    /** The day a month's first fortnight ends, matching the report this sits beside. */
    private static final int FORTNIGHT_BOUNDARY = 15;

    private final ProfitAndLossRepository profitAndLossRepository;
    private final ChargeRecordingGateway chargeRecordingGateway;
    private final Clock clock;

    /** A P&L document's last-updated time, stored in UTC as every stored time is (W-402). */
    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
    }

	private static String sanitizeFinancialYear(LocalDate transactionDate) {
		return FinancialYear.containing(transactionDate).label();
	}


	public ProfitAndLossResponse getProfitAndLoss(UserMail userMail, String financialYear) {
		String email = userMail.getEmail();

		// Read as stored; a year written another way is refused naming the form rather than answered empty (W-320)
		String label = FinancialYear.parse(financialYear).label();
		Optional<ProfitAndLossEntity> optionalProfitAndLoss = profitAndLossRepository.findByEmailAndFinancialYear(email,
				label);
		ProfitAndLossEntity profitAndLossEntity = optionalProfitAndLoss.orElse(new ProfitAndLossEntity());

		return TJsonMapper.safeCopy(profitAndLossEntity, ProfitAndLossResponse.class);
	}

	public void deleteProfitAndLoss(UserMail userMail) {
		profitAndLossRepository.deleteByEmail(userMail.getEmail());
	}

    /**
     * Records a buy that its caller has already priced.
     *
     * <p>{@code PortfolioService.buyStockV2} computes the charge itself, because cost basis is set
     * from it and that has to happen before the lot is written (Chunk 10a). It then hands the result
     * here so the engine runs <b>once</b> per trade rather than once for cost basis and again for
     * the charge record.
     *
     * @param precomputed the computation the caller already obtained and recorded, folded into the
     *                    period's charge summary; empty to price and record the trade here, with no
     *                    charge summary written
     */
    public void updateProfitAndLoss(UserMail userMail, ProfitLossContext profitLossContext,
                                    Optional<ChargeComputation> precomputed) {
        dispatch(userMail, profitLossContext, precomputed);
    }

    private void dispatch(UserMail userMail, ProfitLossContext profitLossContext,
                          Optional<ChargeComputation> precomputed) {
        // Only a buy is folded here; a sale of any kind, or a trade with no side, was skipped without a word until W-386c
        if (profitLossContext.transactionType() == null) {
            throw new IllegalArgumentException("A trade of " + profitLossContext.stockCode() + " names no side: BUY or SELL");
        }
        if (profitLossContext.transactionType() != TransactionType.BUY) {
            throw new IllegalArgumentException("A sale of " + profitLossContext.stockCode() + " is recorded"
                    + " through recordSale, with the trade-outcome rows that hold its figures");
        }
        handleNormalBuyCase(userMail, profitLossContext, precomputed);
    }

    private void handleNormalBuyCase(UserMail userMail, ProfitLossContext profitLossContext,
                                     Optional<ChargeComputation> precomputed) {
        String email = userMail.getEmail();

        LocalDate transactionDate = profitLossContext.date();
        String financialYear = sanitizeFinancialYear(transactionDate);

        Optional<ProfitAndLossEntity> optionalProfitAndLoss = profitAndLossRepository.findByEmailAndFinancialYear(email, financialYear);
        ProfitAndLossEntity profitAndLossEntity = optionalProfitAndLoss.orElse(new ProfitAndLossEntity(email, financialYear));

        // Every asset type reaches the engine (FR-8). A trade already priced is not priced again.
        recordCharge(userMail, profitLossContext, precomputed);


        mergeChargeSummary(profitAndLossEntity, profitLossContext, precomputed, nowUtc());
        profitAndLossRepository.save(profitAndLossEntity);
    }

    /**
     * Records a V2 sale from the trade-outcome rows {@code TradeOutcomeRecorder} saved for it, one per lot — the one
     * place its charges and net profit are computed, so the P&L and {@code trade_outcomes} cannot disagree (W-169).
     *
     * @param rows the rows, in the order of {@code profitLossContext.buyContexts()}, whose lots supply an asset type
     *     the sale does not record; empty when the sale matched nothing
     * @throws IllegalArgumentException if there are rows but not one per lot
     */
    public void recordSale(UserMail userMail, ProfitLossContext profitLossContext,
                           Optional<ChargeComputation> precomputed, List<TradeOutcomeContext> rows) {
        List<BuyContext> lots = profitLossContext.buyContexts();
        if (!rows.isEmpty() && rows.size() != lots.size()) {
            throw new IllegalArgumentException("The sale of " + profitLossContext.stockCode() + " has " + rows.size()
                    + " trade-outcome rows for " + lots.size() + " lots");
        }
        String email = userMail.getEmail();
        LocalDate transactionDate = profitLossContext.date();
        String financialYear = sanitizeFinancialYear(transactionDate);
        ProfitAndLossEntity profitAndLossEntity = profitAndLossRepository.findByEmailAndFinancialYear(email, financialYear)
                .orElse(new ProfitAndLossEntity(email, financialYear));

        LocalDateTime nowUtc = nowUtc();
        for (int i = 0; i < rows.size(); i++) {
            AssetType assetType = assetTypeOf(Optional.ofNullable(profitLossContext.assetType()),
                    lots.get(i).assetType(), profitLossContext.stockCode());
            updateProfitAndLossReport(profitAndLossEntity, profitLossContext.accountType(),
                    InternalContext.of(rows.get(i), transactionDate, assetType, profitLossContext.segment()), nowUtc);
        }

        // Prices the trade only if the caller has not priced it already.
        recordCharge(userMail, profitLossContext, precomputed);
        mergeChargeSummary(profitAndLossEntity, profitLossContext, precomputed, nowUtc);
        profitAndLossRepository.save(profitAndLossEntity);
    }

    /**
     * Folds one trade-outcome row into its year's document (W-283, D-575). The row's own date, account type, asset type
     * and segment place it, as the sale's did.
     *
     * @param nowUtc the document's last-updated time, UTC (W-402)
     * @throws IllegalArgumentException if the row records no asset type
     */
    private static void foldSale(ProfitAndLossEntity profitAndLossEntity, TradeOutcomeContext row, LocalDateTime nowUtc) {
        AssetType assetType = assetTypeOf(Optional.ofNullable(row.getAssetType()), Optional.empty(), row.getStockCode());
        updateProfitAndLossReport(profitAndLossEntity, row.getAccountType(),
                InternalContext.of(row, row.getSellDate(), assetType, row.getSegment()), nowUtc);
    }

    private static void updateProfitAndLossReport(ProfitAndLossEntity profitAndLossEntity, AccountType accountType,
                                                  InternalContext internalContext, LocalDateTime nowUtc) {
        if (accountType == AccountType.SELF) {
            RealisedProfits existingRealisedProfits = TOptional.mapO(profitAndLossEntity.getRealisedProfits(), RealisedProfits.empty());
            RealisedProfits calculatedProfitDetails = calculateProfitDetails(existingRealisedProfits, internalContext, nowUtc);
            profitAndLossEntity.setRealisedProfits(calculatedProfitDetails);
        } else {
            RealisedProfits outSourcedRealisedProfits = TOptional.mapO(profitAndLossEntity.getOutSourcedRealisedProfits(), RealisedProfits.empty());
            RealisedProfits calculatedProfitDetails = calculateProfitDetails(outSourcedRealisedProfits, internalContext, nowUtc);
            profitAndLossEntity.setOutSourcedRealisedProfits(calculatedProfitDetails);
        }
    }

    private static RealisedProfits calculateProfitDetails(RealisedProfits realisedProfits, InternalContext internalContext,
            LocalDateTime nowUtc) {

        updateFinancialReport(splitReport(realisedProfits, internalContext.assetType(), internalContext.segment()),
                internalContext);

        realisedProfits.setLastUpdatedTime(nowUtc);
        return realisedProfits;
    }

    /**
     * The split's report for one asset type and segment, created on first use. A sale with no segment was traded
     * under the entry default, delivery (D-295).
     */
    private static FinancialReport splitReport(RealisedProfits realisedProfits, AssetType assetType,
                                               TradeSegment segment) {
        Map<AssetType, Map<TradeSegment, FinancialReport>> split =
                TOptional.mapO(realisedProfits.getGainsByAssetAndSegment(), new EnumMap<>(AssetType.class));
        FinancialReport report = split.computeIfAbsent(assetType, _ -> new EnumMap<>(TradeSegment.class))
                .computeIfAbsent(segment == null ? TradeSegment.DELIVERY : segment, _ -> FinancialReport.empty());
        realisedProfits.setGainsByAssetAndSegment(split);
        return report;
    }

    /**
     * The sale's asset type, else the lot's, recorded at its buy (D-367). A sale neither records is refused rather
     * than filed under a guess.
     */
    private static AssetType assetTypeOf(Optional<AssetType> sold, Optional<AssetType> lot, String stockCode) {
        return sold.or(() -> lot).orElseThrow(() -> new IllegalArgumentException("Neither the sale of " + stockCode
                + " nor the lot it was sold from records an asset type, so its profit cannot be filed; record the"
                + " asset type on the sale"));
    }

    private static void updateFinancialReport(FinancialReport financialReport, InternalContext internalContext) {
        Map<Month, MonthlyReport> monthlyReports = updateMonthlyReport(financialReport.getMonthlyReport(), internalContext);

        financialReport.setMonthlyReport(monthlyReports);
        updateYearlyTransactionReport(financialReport, internalContext);
    }

    private static Map<Month, MonthlyReport> updateMonthlyReport(Map<Month, MonthlyReport> monthlyReports, InternalContext internalContext) {
        LocalDate transactionDate = internalContext.sellDate();
        Month month = transactionDate.getMonth();
        MonthlyReport monthlyReport = monthlyReports.getOrDefault(month, new MonthlyReport(month));

        FortnightReport fortnightReport;
        if (transactionDate.getDayOfMonth() <= 15) {
            fortnightReport = TOptional.mapO(monthlyReport.getFirstFortnightReport(), FortnightReport.from());
            monthlyReport.setFirstFortnightReport(fortnightReport);
        } else {
            fortnightReport = TOptional.mapO(monthlyReport.getSecondFortnightReport(), FortnightReport.from());
            monthlyReport.setSecondFortnightReport(fortnightReport);
        }

        updateFortnightTransactionReport(fortnightReport, internalContext);
        updateMonthlyTransactionReport(monthlyReport, internalContext);
        monthlyReports.put(month, monthlyReport);

        return monthlyReports;
    }

    /**
     * Accumulation is {@link TMoney#add}, not {@code +=} (TL-8).
     *
     * <p>A period folds in hundreds of paise-scale amounts, and raw {@code double} addition leaves
     * ₹1.00 stored as {@code 0.9999999999999999} — which prints correctly and then fails every
     * exact query and every reconciliation against a broker's statement. The three levels below
     * accumulate the same figures, so all three need it or the year disagrees with its months.
     */
    private static void updateYearlyTransactionReport(FinancialReport financialReport, InternalContext internalContext) {
        financialReport.setPurchaseAmount(TMoney.add(financialReport.getPurchaseAmount(), internalContext.purchaseAmount()));
        financialReport.setSellAmount(TMoney.add(financialReport.getSellAmount(), internalContext.sellAmount()));
        financialReport.setProfit(TMoney.add(financialReport.getProfit(), internalContext.profit()));
        financialReport.setBrokerage(TMoney.add(financialReport.getBrokerage(), internalContext.brokerage()));
        financialReport.setMiscCharges(TMoney.add(financialReport.getMiscCharges(), internalContext.miscCharges()));
    }

    private static void updateMonthlyTransactionReport(MonthlyReport monthlyReport, InternalContext internalContext) {
        monthlyReport.setPurchaseAmount(TMoney.add(monthlyReport.getPurchaseAmount(), internalContext.purchaseAmount()));
        monthlyReport.setSellAmount(TMoney.add(monthlyReport.getSellAmount(), internalContext.sellAmount()));
        monthlyReport.setProfit(TMoney.add(monthlyReport.getProfit(), internalContext.profit()));
        monthlyReport.setBrokerage(TMoney.add(monthlyReport.getBrokerage(), internalContext.brokerage()));
        monthlyReport.setMiscCharges(TMoney.add(monthlyReport.getMiscCharges(), internalContext.miscCharges()));
    }

    private static void updateFortnightTransactionReport(FortnightReport fortnightReport, InternalContext internalContext) {
        fortnightReport.setPurchaseAmount(TMoney.add(fortnightReport.getPurchaseAmount(), internalContext.purchaseAmount()));
        fortnightReport.setSellAmount(TMoney.add(fortnightReport.getSellAmount(), internalContext.sellAmount()));
        fortnightReport.setProfit(TMoney.add(fortnightReport.getProfit(), internalContext.profit()));
        fortnightReport.setBrokerage(TMoney.add(fortnightReport.getBrokerage(), internalContext.brokerage()));
        fortnightReport.setMiscCharges(TMoney.add(fortnightReport.getMiscCharges(), internalContext.miscCharges()));
    }

    /** One lot's share of a V2 sale, as its trade-outcome row computed it. */
    private record InternalContext(double purchaseAmount, double sellAmount, double profit, double brokerage,
                                   double miscCharges, LocalDate sellDate, AssetType assetType, TradeSegment segment) {

        static InternalContext of(TradeOutcomeContext row, LocalDate sellDate, AssetType assetType,
                                  TradeSegment segment) {
            return new InternalContext(row.getCorporateActionAdjustedBuyPrice() * row.getBuyQuantity(),
                    row.getSellPrice() * row.getSellQuantity(), row.getNetProfit(),
                    row.getBuyBrokerCharges() + row.getSellBrokerCharges(),
                    row.getBuyMiscCharges() + row.getSellMiscCharges(), sellDate, assetType, segment);
        }
    }

    /** Prices the trade, unless the caller already did. */
    private void recordCharge(UserMail userMail, ProfitLossContext profitLossContext,
                              Optional<ChargeComputation> precomputed) {
        if (precomputed.isEmpty()) {
            chargeRecordingGateway.record(userMail, profitLossContext);
        }
    }

    /**
     * Folds one trade's computed charges into the period's summary.
     *
     * <p>Only when a computation was <b>passed in</b>; a buy priced here writes no summary.
     *
     * <p>The account split mirrors the report this sits beside — {@code SELF} into
     * {@code realisedProfits}, anything else into {@code outSourcedRealisedProfits} — so the two can
     * be compared bucket for bucket while both are being written.
     *
     * <p>Accumulates rather than recalculates, which is the model {@code ChargeSummaryReport} was
     * built for. The consequence is that reprocessing one trade twice counts it twice; the hierarchy
     * beside it has always had that property. Deriving the summary from {@code user_charges}
     * instead would be idempotent by construction, and is the alternative to revisit when the old
     * hierarchy is deleted.
     */
    private static void mergeChargeSummary(ProfitAndLossEntity profitAndLossEntity,
                                           ProfitLossContext profitLossContext,
                                           Optional<ChargeComputation> precomputed, LocalDateTime nowUtc) {
        if (precomputed.isEmpty()) {
            return;
        }
        foldCharges(profitAndLossEntity, profitLossContext.accountType(), profitLossContext.date(),
                precomputed.get().amountByCode(), nowUtc);
    }

    /**
     * Folds one V2 trade's charges into its year's document (W-283, D-575): nothing when there is no amount.
     */
    private static void foldCharges(ProfitAndLossEntity profitAndLossEntity, AccountType accountType,
                                   LocalDate tradeDate, Map<String, Double> amountByCode, LocalDateTime nowUtc) {
        if (amountByCode.isEmpty()) {
            return;
        }

        boolean self = accountType == AccountType.SELF;
        RealisedProfits realisedProfits = self
                ? TOptional.mapO(profitAndLossEntity.getRealisedProfits(), RealisedProfits.empty())
                : TOptional.mapO(profitAndLossEntity.getOutSourcedRealisedProfits(), RealisedProfits.empty());

        YearlyChargeSummary yearly = realisedProfits.getYearlyChargeSummary();
        if (yearly == null) {
            yearly = new YearlyChargeSummary();
            realisedProfits.setYearlyChargeSummary(yearly);
        }
        yearly.merge(amountByCode, nowUtc);
        mergeIntoMonth(yearly, tradeDate, amountByCode, nowUtc);

        if (self) {
            profitAndLossEntity.setRealisedProfits(realisedProfits);
        } else {
            profitAndLossEntity.setOutSourcedRealisedProfits(realisedProfits);
        }
    }

    /** A fortnight stays null until something is charged in it, so an empty half reads as empty. */
    private static void mergeIntoMonth(YearlyChargeSummary yearly, LocalDate transactionDate,
                                       Map<String, Double> amountByCode, LocalDateTime nowUtc) {
        Month month = transactionDate.getMonth();
        MonthlyChargeSummary monthly = yearly.getMonthlyReport()
                .computeIfAbsent(month, MonthlyChargeSummary::new);

        ChargeSummaryReport half;
        if (transactionDate.getDayOfMonth() <= FORTNIGHT_BOUNDARY) {
            half = TOptional.mapO(monthly.getFirstHalfCharges(), new ChargeSummaryReport());
            monthly.setFirstHalfCharges(half);
        } else {
            half = TOptional.mapO(monthly.getSecondHalfCharges(), new ChargeSummaryReport());
            monthly.setSecondHalfCharges(half);
        }

        half.merge(amountByCode, nowUtc);
        monthly.merge(amountByCode, nowUtc);
    }
}
