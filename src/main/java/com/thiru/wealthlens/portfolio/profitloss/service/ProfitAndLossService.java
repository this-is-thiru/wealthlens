package com.thiru.wealthlens.portfolio.profitloss.service;

import com.thiru.wealthlens.portfolio.charges.dto.context.ChargeComputation;
import com.thiru.wealthlens.portfolio.charges.entity.UserChargeEntity;
import com.thiru.wealthlens.portfolio.charges.entity.model.ChargeSummaryReport;
import com.thiru.wealthlens.portfolio.charges.entity.model.MonthlyChargeSummary;
import com.thiru.wealthlens.portfolio.charges.entity.model.YearlyChargeSummary;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.profitloss.dto.FinancialReportResponse;
import com.thiru.wealthlens.portfolio.profitloss.dto.ProfitAndLossResponse;
import com.thiru.wealthlens.portfolio.profitloss.dto.RealisedProfitsResponse;
import com.thiru.wealthlens.portfolio.profitloss.dto.UnknownCostSale;
import com.thiru.wealthlens.portfolio.profitloss.dto.context.ProfitLossContext;
import com.thiru.wealthlens.portfolio.profitloss.entity.ProfitAndLossEntity;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.FinancialReport;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.FortnightReport;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.MonthlyReport;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.RealisedProfits;
import com.thiru.wealthlens.portfolio.profitloss.entity.model.ReportModel;
import com.thiru.wealthlens.portfolio.profitloss.repository.ProfitAndLossRepository;
import com.thiru.wealthlens.portfolio.trade.dto.TradeOutcomeYearRow;
import com.thiru.wealthlens.portfolio.trade.dto.context.BuyContext;
import com.thiru.wealthlens.portfolio.trade.dto.context.TradeOutcomeContext;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TradeSegment;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TradeOutcomeEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.service.ChargeRecordingGateway;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Accumulates realised profit/loss figures per financial year. Class-level
 * {@link Transactional} ensures save operations are atomic (PostgreSQL's transaction).
 */
@Log4j2
@RequiredArgsConstructor
@Service
@Transactional
public class ProfitAndLossService {

    /** The day a month's first fortnight ends, matching the report this sits beside. */
    private static final int FORTNIGHT_BOUNDARY = 15;

    private final ProfitAndLossRepository profitAndLossRepository;
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final ChargeRecordingGateway chargeRecordingGateway;
    private final ImportFileReads importFileReads;
    private final Clock clock;

    /** A P&L document's last-updated time, stored in UTC as every stored time is (W-402). */
    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
    }

	private static String sanitizeFinancialYear(LocalDate transactionDate) {
		return FinancialYear.containing(transactionDate).label();
	}


	/** One holder's year (W-505a); a year with nothing folded answers empty figures. */
	public ProfitAndLossResponse getProfitAndLoss(UserMail userMail, String accountHolderId, String financialYear) {
		// Read as stored; a year written another way is refused naming the form rather than answered empty (W-320)
		String label = FinancialYear.parse(financialYear).label();
		ProfitAndLossEntity profitAndLossEntity = profitAndLossRepository
				.findByEmailAndAccountHolderIdAndFinancialYear(userMail.getEmail(), accountHolderId, label)
				.orElse(new ProfitAndLossEntity());

		ProfitAndLossResponse response = TJsonMapper.safeCopy(profitAndLossEntity, ProfitAndLossResponse.class);
		attachCostEvidence(response, yearRows(userMail.getEmail(), accountHolderId, label));
		return response;
	}

	/** Every holder's year added into one (W-728); it names no holder. */
	@Transactional(readOnly = true)
	public ProfitAndLossResponse getEveryHoldersProfitAndLoss(UserMail userMail, String financialYear) {
		String label = FinancialYear.parse(financialYear).label();
		List<ProfitAndLossEntity> years = profitAndLossRepository.findByEmailAndFinancialYear(userMail.getEmail(), label);
		ProfitAndLossEntity everyHolders = new ProfitAndLossEntity(userMail.getEmail(), null, label);
		everyHolders.setRealisedProfits(EveryHoldersProfits.sumOf(
				years.stream().map(ProfitAndLossEntity::getRealisedProfits).filter(Objects::nonNull).toList()));

		ProfitAndLossResponse response = TJsonMapper.safeCopy(everyHolders, ProfitAndLossResponse.class);
		attachCostEvidence(response, years.stream()
				.flatMap(year -> yearRows(userMail.getEmail(), year.getAccountHolderId(), label).stream()).toList());
		return response;
	}

	/** The financial years with figures, newest first, of one holder or of every one (W-728). */
	@Transactional(readOnly = true)
	public List<String> financialYears(UserMail userMail, Optional<String> accountHolderId) {
		return profitAndLossRepository.findFinancialYears(userMail.getEmail(), accountHolderId.orElse(null));
	}

	private static void attachCostEvidence(ProfitAndLossResponse response, List<TradeOutcomeYearRow> rows) {
		if (rows.isEmpty()) {
			return;
		}
		List<TradeOutcomeYearRow> ordered = rows.stream()
				.sorted(Comparator.comparing(TradeOutcomeYearRow::sellDate, Comparator.nullsLast(Comparator.naturalOrder()))
						.thenComparing(TradeOutcomeYearRow::id, Comparator.nullsLast(Comparator.naturalOrder())))
				.toList();
		Set<CostEvidence> yearEvidence = EnumSet.noneOf(CostEvidence.class);
		List<UnknownCostSale> yearUnknown = new ArrayList<>();
		Map<FinancialReportResponse, List<UnknownCostSale>> unknownByReport = new IdentityHashMap<>();
		for (TradeOutcomeYearRow row : ordered) {
			CostEvidence evidence = evidenceOf(row);
			yearEvidence.add(evidence);
			UnknownCostSale unknownSale = evidence == CostEvidence.UNKNOWN_COST ? unknownSaleOf(row) : null;
			if (unknownSale != null) {
				yearUnknown.add(unknownSale);
			}
			if (row.assetType() == null) {
				continue;
			}
			FinancialReportResponse report = splitResponse(response, row.assetType(), row.segment());
			report.getCostEvidence().add(evidence);
			if (unknownSale != null) {
				unknownByReport.computeIfAbsent(report, _ -> new ArrayList<>()).add(unknownSale);
			}
		}
		response.setCostEvidence(yearEvidence);
		response.setUnknownCostSales(List.copyOf(yearUnknown));
		unknownByReport.forEach((report, sales) -> report.setUnknownCostSales(List.copyOf(sales)));
	}

	private static FinancialReportResponse splitResponse(ProfitAndLossResponse response, AssetType assetType, TradeSegment segment) {
		RealisedProfitsResponse realised = response.getRealisedProfits();
		if (realised == null) {
			realised = new RealisedProfitsResponse();
			response.setRealisedProfits(realised);
		}
		Map<AssetType, Map<TradeSegment, FinancialReportResponse>> split =
				TOptional.mapO(realised.getGainsByAssetAndSegment(), new EnumMap<>(AssetType.class));
		FinancialReportResponse report = split.computeIfAbsent(assetType, _ -> new EnumMap<>(TradeSegment.class))
				.computeIfAbsent(segment == null ? TradeSegment.DELIVERY : segment, _ -> FinancialReportResponse.empty());
		realised.setGainsByAssetAndSegment(split);
		return report;
	}

	private static CostEvidence evidenceOf(TradeOutcomeYearRow row) {
		return row.costEvidence() == null ? CostEvidence.COMPLETE : row.costEvidence();
	}

	private static UnknownCostSale unknownSaleOf(TradeOutcomeYearRow row) {
		double quantity = row.sellQuantity() == null ? 0.0 : row.sellQuantity();
		return new UnknownCostSale(row.id(), row.stockCode(), row.sellDate(), quantity, row.totalSellValue(),
				row.stockName(), row.brokerName(), row.accountHolderId());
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

        ProfitAndLossEntity profitAndLossEntity = yearOf(email, profitLossContext, financialYear);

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
        ProfitAndLossEntity profitAndLossEntity = yearOf(email, profitLossContext, financialYear);

        LocalDateTime nowUtc = nowUtc();
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).getCostEvidence() == CostEvidence.UNKNOWN_COST) {
                continue;
            }
            AssetType assetType = assetTypeOf(Optional.ofNullable(profitLossContext.assetType()),
                    lots.get(i).assetType(), profitLossContext.stockCode());
            foldGains(profitAndLossEntity, InternalContext.of(rows.get(i), transactionDate, assetType, profitLossContext.segment()),
                    nowUtc);
        }

        // W-509: the year's figures become the exact sum of its stored sale rows, rounded once. The fold above only built the
        // year, month and fortnight periods; the outcome rows {@code TradeOutcomeRecorder} saved for this sale, and every
        // earlier one, are what the figures are the sum of.
        sumExactly(profitAndLossEntity, yearRows(email, profitLossContext.accountHolderId(), financialYear));

        recordSaleCharges(userMail, profitLossContext, precomputed, profitAndLossEntity, nowUtc);
    }

    /** Folds a staged sale's charges while its gains still belong to the pending rebuild. */
    public void recordSaleCharges(UserMail user, ProfitLossContext context, Optional<ChargeComputation> computation) {
        ProfitAndLossEntity year = yearOf(user.getEmail(), context, sanitizeFinancialYear(context.date()));
        recordSaleCharges(user, context, computation, year, nowUtc());
    }

    private void recordSaleCharges(UserMail user, ProfitLossContext context, Optional<ChargeComputation> computation,
                                   ProfitAndLossEntity year, LocalDateTime recordedAt) {
        recordCharge(user, context, computation);
        mergeChargeSummary(year, context, computation, recordedAt);
        profitAndLossRepository.save(year);
    }

    /**
     * One holder's year, its gains folded again from the year's outcome rows, each figure the exact sum of its sales rounded
     * once (W-540d2a, W-540d Q2 a, W-508, W-509): the gains become a projection of the rows, and a rebuild cannot leave them
     * drifting from them. Order no longer matters, the figures being the sum of the rows rather than a running total. The year's
     * charge summary is kept, since a rebuild prices nothing. A year left with no row has its gains emptied; a year never folded
     * stays absent.
     */
    public void recomputeGains(String email, String holderId, String financialYear, List<TradeOutcomeEntity> rows) {
        Optional<ProfitAndLossEntity> existing = profitAndLossRepository
                .findByEmailAndAccountHolderIdAndFinancialYear(email, holderId, financialYear);
        if (existing.isEmpty() && rows.isEmpty()) {
            return;
        }
        ProfitAndLossEntity year = existing.orElseGet(() -> new ProfitAndLossEntity(email, holderId, financialYear));
        RealisedProfits realised = TOptional.mapO(year.getRealisedProfits(), RealisedProfits.empty());
        realised.setGainsByAssetAndSegment(new EnumMap<>(AssetType.class));
        year.setRealisedProfits(realised);
        LocalDateTime nowUtc = nowUtc();
        List<TradeOutcomeYearRow> knownRows = rows.stream()
                .filter(row -> row.getCostEvidence() != CostEvidence.UNKNOWN_COST)
                .map(TradeOutcomeYearRow::of)
                .toList();
        knownRows.forEach(row -> foldGains(year, InternalContext.of(row), nowUtc));
        sumExactly(year, knownRows);
        profitAndLossRepository.save(year);
    }

    /**
     * One holder's year, its charge summary folded again from the year's remaining {@link UserChargeEntity} rows
     * (W-586g g3, D-1473 C4): produces the same summary {@link #mergeChargeSummary} builds for those rows, leaving
     * realised gains untouched. A year left with no charges has its charge summary cleared; a year never folded stays absent.
     */
    public void recomputeCharges(String email, String holderId, String financialYear, List<UserChargeEntity> charges) {
        Optional<ProfitAndLossEntity> existing = profitAndLossRepository
                .findByEmailAndAccountHolderIdAndFinancialYear(email, holderId, financialYear);
        if (existing.isEmpty() && charges.isEmpty()) {
            return;
        }
        ProfitAndLossEntity year = existing.orElseGet(() -> new ProfitAndLossEntity(email, holderId, financialYear));
        RealisedProfits realised = TOptional.mapO(year.getRealisedProfits(), RealisedProfits.empty());
        realised.setYearlyChargeSummary(null);
        year.setRealisedProfits(realised);
        LocalDateTime nowUtc = nowUtc();
        for (UserChargeEntity charge : charges) {
            if (charge.getTransactionDate() != null && charge.getAmountByCode() != null) {
                foldCharges(year, charge.getTransactionDate(), charge.getAmountByCode(), nowUtc);
            }
        }
        profitAndLossRepository.save(year);
    }

    /**
     * The year's stored sale rows for one holder as a projection, the property rows left out in SQL because a property
     * sale is not folded here (W-509, W-604 p3, D-1480).
     */
    private List<TradeOutcomeYearRow> yearRows(String email, String holderId, String financialYear) {
        FinancialYear year = FinancialYear.parse(financialYear);
        return tradeOutcomeRepository.findHolderYearRows(email, holderId, year.startsOn(), year.endsOn());
    }

    /**
     * The year of the holder the trade names (W-505a), made on first use. A trade naming no holder is refused: its figures would
     * land on no one's row.
     */
    private ProfitAndLossEntity yearOf(String email, ProfitLossContext profitLossContext, String financialYear) {
        String holderId = profitLossContext.accountHolderId();
        if (holderId == null) {
            throw new IllegalStateException("The trade " + profitLossContext.transactionId() + " names no account holder,"
                    + " so its profit and loss has no row to fold into");
        }
        return importFileReads.year(email, holderId, financialYear, () -> profitAndLossRepository
                .findByEmailAndAccountHolderIdAndFinancialYear(email, holderId, financialYear)
                .orElseGet(() -> new ProfitAndLossEntity(email, holderId, financialYear)));
    }

    private static void foldGains(ProfitAndLossEntity profitAndLossEntity, InternalContext internalContext, LocalDateTime nowUtc) {
        RealisedProfits existing = TOptional.mapO(profitAndLossEntity.getRealisedProfits(), RealisedProfits.empty());
        profitAndLossEntity.setRealisedProfits(calculateProfitDetails(existing, internalContext, nowUtc));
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

        FortnightReport fortnightReport = fortnightOf(monthlyReport, transactionDate);
        updateFortnightTransactionReport(fortnightReport, internalContext);
        updateMonthlyTransactionReport(monthlyReport, internalContext);
        monthlyReports.put(month, monthlyReport);

        return monthlyReports;
    }

    /** The half of the month a date falls in, created on first use. */
    private static FortnightReport fortnightOf(MonthlyReport monthlyReport, LocalDate date) {
        if (date.getDayOfMonth() <= FORTNIGHT_BOUNDARY) {
            FortnightReport first = TOptional.mapO(monthlyReport.getFirstFortnightReport(), FortnightReport.from());
            monthlyReport.setFirstFortnightReport(first);
            return first;
        }
        FortnightReport second = TOptional.mapO(monthlyReport.getSecondFortnightReport(), FortnightReport.from());
        monthlyReport.setSecondFortnightReport(second);
        return second;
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

    /**
     * Replaces every year, month and fortnight report's five figures with the exact sum of the sales that fall in it, rounded
     * once (W-508, W-509). Folding with {@link TMoney#add} rounds the running total after every sale, so a period whose sales
     * carry fractions of a paisa drifts: a year stored as its sales' exact sum would disagree with the fold by a paisa.
     *
     * <p>Profit is already canonical per row ({@code SaleApportionment}); purchase and sell amounts, the product of a price and
     * a quantity, are not, so the drift shows first in them.
     */
    private static void sumExactly(ProfitAndLossEntity year, List<TradeOutcomeYearRow> rows) {
        Map<ReportModel, List<InternalContext>> salesByReport = new IdentityHashMap<>();
        for (TradeOutcomeYearRow row : rows) {
            if (row.costEvidence() == CostEvidence.UNKNOWN_COST) {
                continue;
            }
            InternalContext sale = InternalContext.of(row);
            reportsOf(year, sale).forEach(report -> salesByReport.computeIfAbsent(report, _ -> new ArrayList<>()).add(sale));
        }
        salesByReport.forEach(ProfitAndLossService::sumExactly);
    }

    /** The year's, its month's and its fortnight's report for a sale: the three periods the fold added it to. */
    private static List<ReportModel> reportsOf(ProfitAndLossEntity year, InternalContext sale) {
        FinancialReport report = splitReport(year.getRealisedProfits(), sale.assetType(), sale.segment());
        MonthlyReport month = report.getMonthlyReport().computeIfAbsent(sale.sellDate().getMonth(), MonthlyReport::new);
        return List.of(report, month, fortnightOf(month, sale.sellDate()));
    }

    private static void sumExactly(ReportModel report, List<InternalContext> sales) {
        report.setPurchaseAmount(TMoney.sum(sales.stream().map(InternalContext::purchaseAmount).toList()));
        report.setSellAmount(TMoney.sum(sales.stream().map(InternalContext::sellAmount).toList()));
        report.setProfit(TMoney.sum(sales.stream().map(InternalContext::profit).toList()));
        report.setBrokerage(TMoney.sum(sales.stream().map(InternalContext::brokerage).toList()));
        report.setMiscCharges(TMoney.sum(sales.stream().map(InternalContext::miscCharges).toList()));
    }

    /** One lot's share of a V2 sale, as its trade-outcome row computed it. */
    private record InternalContext(double purchaseAmount, double sellAmount, double profit, double brokerage,
                                   double miscCharges, LocalDate sellDate, AssetType assetType, TradeSegment segment) {

        /** A stored row as the sale folded it: the sale's own segment, and the lot's asset type the row records. */
        static InternalContext of(TradeOutcomeYearRow row) {
            return new InternalContext(row.corporateActionAdjustedBuyPrice() * amount(row.buyQuantity()),
                    row.sellPrice() * amount(row.sellQuantity()), row.netProfit(),
                    row.buyBrokerCharges() + row.sellBrokerCharges(),
                    row.buyMiscCharges() + row.sellMiscCharges(), row.sellDate(), row.assetType(), row.segment());
        }

        private static double amount(Double quantity) {
            return quantity == null ? 0.0 : quantity;
        }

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
        foldCharges(profitAndLossEntity, profitLossContext.date(), precomputed.get().amountByCode(), nowUtc);
    }

    /**
     * Folds one V2 trade's charges into its year's document (W-283, D-575): nothing when there is no amount.
     */
    static void foldCharges(ProfitAndLossEntity profitAndLossEntity, LocalDate tradeDate, Map<String, Double> amountByCode,
                            LocalDateTime nowUtc) {
        if (amountByCode.isEmpty()) {
            return;
        }

        RealisedProfits realisedProfits = TOptional.mapO(profitAndLossEntity.getRealisedProfits(), RealisedProfits.empty());

        YearlyChargeSummary yearly = realisedProfits.getYearlyChargeSummary();
        if (yearly == null) {
            yearly = new YearlyChargeSummary();
            realisedProfits.setYearlyChargeSummary(yearly);
        }
        yearly.merge(amountByCode, nowUtc);
        mergeIntoMonth(yearly, tradeDate, amountByCode, nowUtc);

        profitAndLossEntity.setRealisedProfits(realisedProfits);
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
