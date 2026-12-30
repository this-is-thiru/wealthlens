package com.thiru.wealthlens.portfolio.holding.service;

import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.dto.BrokerHolding;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingEntryFilter;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingStatement;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingsReconciliation;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingsReconciliation.AppSide;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingsReconciliation.IsinMismatch;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingsReconciliation.Line;
import com.thiru.wealthlens.portfolio.holding.dto.enums.ReconciliationCause;
import com.thiru.wealthlens.portfolio.holding.dto.enums.ReconciliationStatus;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.holding.repository.PortfolioRepository;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuildDryRun;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingRebuildDryRun.FamilyReplay;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal;
import com.thiru.wealthlens.portfolio.importing.service.parser.FyersHoldings;
import com.thiru.wealthlens.portfolio.importing.service.parser.UpstoxHoldings;
import com.thiru.wealthlens.portfolio.importing.service.parser.ZerodhaHoldings;
import com.thiru.wealthlens.portfolio.instrument.dto.InstrumentLabel;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.AssetType;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.StockLastTrade;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.dto.enums.PendingTradeStatus;
import com.thiru.wealthlens.portfolio.trade.repository.PendingTradeRepository;
import com.thiru.wealthlens.portfolio.trade.repository.TransactionRepository;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Sets a broker's holdings statement beside the app's open lots for that broker and holder (W-355a, D-1181), so a missing trade, a
 * rename or a corporate action shows up without a script (D-849). Read-only: nothing of the file is kept.
 *
 * <p>Instruments meet by ISIN through the registry (W-440b) — every statement read so far carries one on every row. Quantities are
 * compared exactly at the statement's scale (C2a); averages are shown, never judged, since the broker's and the app's differ by
 * design; a statement that cuts fund units (Upstox) has a fund equal within one step of its scale (C5a). An ISIN the registry lacks is listed, not refused (C3a). The app's side is its open lots as they stand (C7a); the dates
 * that say whether the app is behind the statement, or already past it, are published with the lines.
 */
@Service
@Log4j2
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class HoldingsReconciliationService {

    private static final BigDecimal HALF = new BigDecimal("0.5");

    private final InstrumentAliasService instrumentAliasService;
    private final InstrumentService instrumentService;
    private final PortfolioRepository portfolioRepository;
    private final TransactionRepository transactionRepository;
    private final HoldingLedger holdingLedger;
    private final AccountHolders accountHolders;
    private final HoldingRebuildDryRun holdingRebuildDryRun;
    private final PendingTradeRepository pendingTradeRepository;
    private final CorporateActionRepository corporateActionRepository;
    private final AppliedCorporateActionRepository appliedCorporateActionRepository;
    private final Clock clock;

    /** @param accountHolderId the holder the statement is of, by its id; none is the login's own (W-502a) */
    public HoldingsReconciliation reconcile(UserMail userMail, BrokerName brokerName, Optional<String> accountHolderId, MultipartFile file) {
        String email = userMail.getEmail();
        AccountHolderEntity holder = accountHolders.resolve(email, accountHolderId);
        String holderId = holder.getId();
        HoldingStatement statement = read(file, brokerName);
        Map<String, List<AssetEntity>> openLots = portfolioRepository.findHeldAt(email, brokerName, holderId).stream()
                .collect(Collectors.groupingBy(AssetEntity::getStockCode, TreeMap::new, Collectors.toList()));
        ReconciliationContext context = new ReconciliationContext(email, holderId, brokerName,
                holdingLedger.entriesOf(email, HoldingEntryFilter.ofAccount(brokerName, holderId)));
        Map<String, LocalDate> lastTrades = transactionRepository.findLastTradeDates(email, brokerName, holderId).stream()
                .collect(Collectors.toMap(StockLastTrade::stockCode, StockLastTrade::lastTradeDate));

        List<Line> lines = new ArrayList<>();
        Map<String, BrokerHolding> registered = new HashMap<>();
        for (BrokerHolding holding : statement.holdings()) {
            Optional<String> stockCode = instrumentAliasService.stockCodeOf(InstrumentAliasKind.ISIN, null, holding.isin());
            if (stockCode.isEmpty()) {
                lines.add(new Line(Optional.empty(), Optional.of(holding), Optional.empty(), Optional.empty(),
                        ReconciliationStatus.UNREGISTERED, Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Optional.empty()));
                continue;
            }
            BrokerHolding earlier = registered.putIfAbsent(stockCode.get(), holding);
            if (earlier != null) {
                throw FileRefusal.atRow(FileRefusal.Reason.HOLDING_LISTED_TWICE, holding.row(), "Rows " + earlier.row() + " and " + holding.row() + " (ISINs " + earlier.isin() + " and "
                        + holding.isin() + ") both name " + stockCode.get() + " in the registry; the statement holds each once");
            }
            Optional<IsinMismatch> isinMismatch = isinMismatch(stockCode.get(), holding.isin(), statement.statementDate());
            lines.add(line(context, stockCode.get(), Optional.of(holding), openLots, lastTrades, statement, isinMismatch));
        }
        openLots.keySet().stream().filter(stockCode -> !registered.containsKey(stockCode))
                .forEach(stockCode -> lines.add(line(context, stockCode, Optional.empty(), openLots, lastTrades, statement, Optional.empty())));

        Optional<LocalDate> recordedThrough = lastTrades.values().stream().max(Comparator.naturalOrder());
        List<LocalDate> later = transactionRepository.findTradeDatesAfter(email, brokerName, holderId, statement.statementDate());
        log.info("Holdings reconciliation for {}: {} lines from {} statement rows", brokerName, lines.size(), statement.holdings().size());
        return new HoldingsReconciliation(brokerName, holder.getName(), statement.statementDate(), recordedThrough, later, labelled(lines));
    }

    static HoldingStatement read(MultipartFile file, BrokerName brokerName) {
        FileRefusal.requireContent(file);
        try (InputStream in = file.getInputStream()) {
            return switch (brokerName) {
                case FYERS -> FyersHoldings.read(in);
                case ZERODHA -> ZerodhaHoldings.read(in);
                case UPSTOX -> UpstoxHoldings.read(in);
            };
        } catch (IOException unreadable) {
            throw new UncheckedIOException("The uploaded file could not be read", unreadable);
        }
    }

    private List<Line> labelled(List<Line> lines) {
        Map<String, InstrumentLabel> labels = instrumentService.labelsOf(lines.stream().flatMap(line -> line.stockCode().stream())
                .collect(Collectors.toSet()));
        return lines.stream().map(line -> line.labelled(line.stockCode().map(labels::get))).toList();
    }

    private Optional<IsinMismatch> isinMismatch(String stockCode, String statementIsin, LocalDate statementDate) {
        Optional<String> inForce = instrumentAliasService.isinOn(stockCode, statementDate);
        if (inForce.isPresent() && inForce.get().equals(statementIsin)) {
            return Optional.empty();
        }
        return Optional.of(new IsinMismatch(statementIsin, inForce));
    }

    private static String isinNotice(String stockCode, IsinMismatch mismatch, LocalDate statementDate) {
        String statementIsin = mismatch.statementIsin();
        return mismatch.isinInForce()
                .map(current -> "Statement ISIN " + statementIsin + " is not " + stockCode + "'s on " + statementDate
                        + "; the ISIN in force then is " + current)
                .orElse("Statement ISIN " + statementIsin + " is not " + stockCode + "'s on " + statementDate
                        + "; no ISIN is in force then");
    }

    private Line line(ReconciliationContext context, String stockCode, Optional<BrokerHolding> broker,
                      Map<String, List<AssetEntity>> openLots, Map<String, LocalDate> lastTrades, HoldingStatement statement,
                      Optional<IsinMismatch> isinMismatch) {
        String email = context.email();
        String holderId = context.holderId();
        BrokerName brokerName = context.brokerName();
        List<AssetEntity> lots = openLots.getOrDefault(stockCode, List.of());
        double openQuantity = lots.stream().mapToDouble(AssetEntity::getQuantity).sum();
        HoldingKey key = new HoldingKey(email, stockCode, brokerName, holderId);
        Optional<FamilyReplay> family = holdingRebuildDryRun.familyOf(email, key);
        Optional<Double> replayed = family.map(replay -> replay.replayed().lots().stream()
                .filter(lot -> key.equals(HoldingKey.of(lot)) && lot.getQuantity() != null && lot.getQuantity() > 0)
                .mapToDouble(AssetEntity::getQuantity).sum());
        AppSide app = new AppSide(openQuantity, replayed, averagePrice(lots, openQuantity),
                Optional.ofNullable(lastTrades.get(stockCode)));
        int quantityDecimals = statement.quantityDecimals();
        boolean fundUnits = !lots.isEmpty() && lots.stream().allMatch(lot -> lot.getAssetType() == AssetType.MUTUAL_FUND);
        ReconciliationStatus status;
        double gap;
        if (statement.cutsFundUnits() && fundUnits && broker.isPresent()) {
            BigDecimal exact = BigDecimal.valueOf(broker.get().quantity()).subtract(BigDecimal.valueOf(openQuantity));
            gap = exact.doubleValue();
            boolean withinAStep = exact.abs().compareTo(BigDecimal.ONE.movePointLeft(quantityDecimals)) < 0;
            status = withinAStep ? ReconciliationStatus.EQUAL : ReconciliationStatus.QUANTITY_DIFFERS;
        } else {
            long atBroker = steps(broker.map(BrokerHolding::quantity).orElse(0.0), quantityDecimals);
            long inApp = steps(openQuantity, quantityDecimals);
            gap = BigDecimal.valueOf(atBroker - inApp, quantityDecimals).doubleValue();
            status = status(broker.isPresent(), inApp > 0, atBroker == inApp);
        }
        List<ReconciliationCause> causes = status == ReconciliationStatus.EQUAL
                ? List.of() : causes(context, stockCode, broker, family, replayed);
        return new Line(Optional.of(stockCode), broker, Optional.of(app), Optional.of(gap), status,
                isinMismatch.map(mismatch -> isinNotice(stockCode, mismatch, statement.statementDate())), causes, isinMismatch, Optional.empty(), Optional.empty());
    }

    /**
     * The facts that can explain a difference for one key (W-540o O2): a pending row of it, the replay's V1 or flowless trade, an
     * unapplied action of the stock, and — only when none of those applies — the statement holding more than the replay.
     */
    private List<ReconciliationCause> causes(ReconciliationContext context, String stockCode, Optional<BrokerHolding> broker, Optional<FamilyReplay> family,
                                             Optional<Double> replayed) {
        String email = context.email();
        String holderId = context.holderId();
        BrokerName brokerName = context.brokerName();
        List<ReconciliationCause> causes = new ArrayList<>();
        if (!pendingTradeRepository
                .findByEmailAndStockCodeAndBrokerNameAndAccountHolderIdAndStatusOrderByExecutedAtAscFileRowAsc(
                        email, stockCode, brokerName, holderId, PendingTradeStatus.PENDING).isEmpty()) {
            causes.add(ReconciliationCause.PENDING_ROW);
        }
        if (family.map(FamilyReplay::hasV1OrFlowlessTrade).orElse(false)) {
            causes.add(ReconciliationCause.V1_OR_FLOWLESS_TRADE);
        }
        if (unappliedActionExists(context, stockCode)) {
            causes.add(ReconciliationCause.ACTION_NOT_APPLIED);
        }
        if (causes.isEmpty()) {
            // A key the replay could not run says nothing about a transfer, so it stays unexplained
            boolean brokerHoldsMore = broker.isPresent() && replayed.isPresent() && broker.get().quantity() > replayed.get();
            causes.add(brokerHoldsMore ? ReconciliationCause.TRANSFER_NOT_RECORDED : ReconciliationCause.UNEXPLAINED);
        }
        return causes;
    }

    /**
     * An action of the stock due between the key's first held share and today that the ledger has not applied. Its boundary is the
     * ex-date, else the record date, as {@code TradeCorporateActions.dueActions} reads it (W-556).
     */
    private boolean unappliedActionExists(ReconciliationContext context, String stockCode) {
        Optional<LocalDate> firstHeld = firstHeldDate(context, stockCode);
        if (firstHeld.isEmpty()) {
            return false;
        }
        LocalDate today = LocalDate.now(clock);
        List<CorporateActionEntity> due = corporateActionRepository
                .findByStockCodeAndTypeIn(stockCode, CorporateActionType.FILTERABLE_CORPORATE_ACTIONS).stream().filter(action -> {
                    LocalDate boundary = action.getExDate() != null ? action.getExDate() : action.getRecordDate();
                    return boundary != null && boundary.isAfter(firstHeld.get()) && !boundary.isAfter(today);
                }).toList();
        Set<String> applied = appliedCorporateActionRepository.appliedAmong(due, context.email(), context.brokerName());
        return due.stream().anyMatch(action -> !applied.contains(action.getId()));
    }

    /** The first day the key held a share, however it came; an action's own allotment follows one that was held already. */
    private static Optional<LocalDate> firstHeldDate(ReconciliationContext context, String stockCode) {
        HoldingKey key = new HoldingKey(context.email(), stockCode, context.brokerName(), context.holderId());
        return context.entries().stream()
                .filter(entry -> !isActionAllotment(entry) && entry.quantityChange(key) != 0)
                .map(HoldingEntry::date).min(Comparator.naturalOrder());
    }

    private static boolean isActionAllotment(HoldingEntry entry) {
        return switch (entry) {
            case HoldingEntry.Trade trade -> trade.row().getCorporateActionType() != null;
            case HoldingEntry.Movement _, HoldingEntry.Transfer _ -> false;
        };
    }

    /** The user, holder and broker one reconciliation is of (W-540o), and that holder's entries at that broker. */
    private record ReconciliationContext(String email, String holderId, BrokerName brokerName, List<HoldingEntry> entries) {
    }

    private static ReconciliationStatus status(boolean atBroker, boolean inApp, boolean equal) {
        if (!inApp) {
            return ReconciliationStatus.ONLY_AT_BROKER;
        }
        if (!atBroker) {
            return ReconciliationStatus.ONLY_IN_APP;
        }
        return equal ? ReconciliationStatus.EQUAL : ReconciliationStatus.QUANTITY_DIFFERS;
    }

    private static Optional<Double> averagePrice(List<AssetEntity> lots, double openQuantity) {
        if (lots.isEmpty()) {
            return Optional.empty();
        }
        double cost = lots.stream().mapToDouble(lot -> lot.getPrice() * lot.getQuantity()).sum();
        return Optional.of(cost / openQuantity);
    }

    /**
     * A quantity in steps of the statement's last decimal, half up — 9.996 at two decimals is 1,000 steps — so the comparison is
     * exact at the statement's scale (C2a). Quantities are never negative, so adding half and dropping the fraction is half up.
     */
    private static long steps(double quantity, int decimals) {
        return BigDecimal.valueOf(quantity).movePointRight(decimals).add(HALF).toBigInteger().longValueExact();
    }
}
