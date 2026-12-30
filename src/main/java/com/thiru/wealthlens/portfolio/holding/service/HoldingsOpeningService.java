package com.thiru.wealthlens.portfolio.holding.service;

import com.thiru.wealthlens.portfolio.holding.dto.BrokerHolding;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingStatement;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingsOpeningResponse;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingsOpeningResponse.OpeningLine;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingsOpeningResponse.SkipReason;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingsOpeningResponse.SkippedLine;
import com.thiru.wealthlens.portfolio.holding.dto.OpeningRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementRequest;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementResponse;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionMode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.CostEvidence;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementReasonCode;
import com.thiru.wealthlens.portfolio.holding.dto.enums.OpeningSource;
import com.thiru.wealthlens.portfolio.holding.entity.AccountHolderEntity;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.importing.dto.BrokerImportStartRequest;
import com.thiru.wealthlens.portfolio.importing.dto.FileRefusal;
import com.thiru.wealthlens.portfolio.importing.service.BrokerImportStartService;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentAliasKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.shared.dto.EntryDate;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.FieldFault;
import com.thiru.wealthlens.shared.exception.RequestRefusal;
import com.thiru.wealthlens.shared.util.money.TMoney;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Creates opening positions from a broker's holdings statement of today (W-591, D-1434). Preview ({@code confirm=false})
 * answers every line that would be opened and every line skipped without writing; {@code confirm=true} records all openings
 * and sets the broker import start to the next day in one transaction.
 */
@Log4j2
@Service
@Transactional
@RequiredArgsConstructor
public class HoldingsOpeningService {

    private final InstrumentAliasService instrumentAliasService;
    private final AccountHolders accountHolders;
    private final SecurityMovementService securityMovementService;
    private final BrokerImportStartService brokerImportStartService;
    private final Clock clock;

    public HoldingsOpeningResponse open(UserMail userMail, BrokerName brokerName, Optional<String> accountHolderId,
                                        LocalDate acquiredOnOrBefore, boolean confirm, boolean allowUnknownCost,
                                        MultipartFile file) {
        HoldingStatement statement = HoldingsReconciliationService.read(file, brokerName);
        return openStatement(userMail, brokerName, accountHolderId, acquiredOnOrBefore, confirm, allowUnknownCost, statement);
    }

    HoldingsOpeningResponse openStatement(UserMail userMail, BrokerName brokerName, Optional<String> accountHolderId,
                                          LocalDate acquiredOnOrBefore, boolean confirm, boolean allowUnknownCost,
                                          HoldingStatement statement) {
        LocalDate statementDate = statement.statementDate();
        requireToday(statementDate);
        if (acquiredOnOrBefore.isBefore(EntryDate.EARLIEST)) {
            throw RequestRefusal.inField("Parameter", "acquiredOnOrBefore", FieldFault.Reason.TOO_EARLY, EntryDate.NEEDS);
        }
        if (acquiredOnOrBefore.isAfter(statementDate)) {
            throw OpeningRefusal.of(OpeningRefusal.Reason.ACQUIRED_AFTER_STATEMENT, statementDate, "acquiredOnOrBefore " + acquiredOnOrBefore
                    + " is after the statement date " + statementDate);
        }
        AccountHolderEntity holder = accountHolders.resolve(userMail.getEmail(), accountHolderId);
        Optional<LocalDate> existingStart = brokerImportStartService.startOf(userMail, brokerName, holder.getId());
        LocalDate targetStart = resolveImportStart(brokerName, statementDate, existingStart);

        OpeningContext ctx = new OpeningContext(userMail, brokerName, holder, statementDate, acquiredOnOrBefore,
                confirm, allowUnknownCost);
        List<OpeningLine> openings = new ArrayList<>();
        List<SkippedLine> skipped = new ArrayList<>();
        Map<String, BrokerHolding> seen = new HashMap<>();
        for (BrokerHolding holding : statement.holdings()) {
            processHolding(ctx, holding, seen, openings, skipped);
        }
        if (confirm && existingStart.isEmpty()) {
            brokerImportStartService.setStart(userMail, new BrokerImportStartRequest(brokerName, holder.getId(), targetStart));
        }
        log.info("Holdings openings for {} (confirm={}): {} openings, {} skipped", brokerName, confirm,
                openings.size(), skipped.size());
        return new HoldingsOpeningResponse(brokerName, holder.getName(), statementDate, acquiredOnOrBefore,
                confirm, targetStart, openings, skipped);
    }

    private void requireToday(LocalDate statementDate) {
        LocalDate today = LocalDate.now(clock);
        if (statementDate.isBefore(today)) {
            throw OpeningRefusal.of(OpeningRefusal.Reason.STATEMENT_NOT_OF_TODAY, statementDate, "Statement date " + statementDate
                    + " is before today (" + today + "): a holdings statement can open only today's position;"
                    + " enter earlier openings by hand");
        }
    }

    private static LocalDate resolveImportStart(BrokerName brokerName, LocalDate statementDate,
                                                Optional<LocalDate> existingStart) {
        if (existingStart.isPresent() && !existingStart.get().isAfter(statementDate)) {
            throw OpeningRefusal.of(OpeningRefusal.Reason.IMPORT_START_ALREADY_SET, existingStart.get(), "Imports from " + brokerName + " for this account holder start on "
                    + existingStart.get() + ", which is on or before the statement date " + statementDate
                    + "; later tradebooks must not record trades the statement already holds");
        }
        return existingStart.orElseGet(() -> statementDate.plusDays(1));
    }

    private void processHolding(OpeningContext ctx, BrokerHolding holding, Map<String, BrokerHolding> seen,
                                List<OpeningLine> openings, List<SkippedLine> skipped) {
        Optional<String> resolved = instrumentAliasService.stockCodeOf(InstrumentAliasKind.ISIN, null, holding.isin());
        if (resolved.isEmpty()) {
            skipped.add(new SkippedLine(holding.row(), holding.name(), holding.isin(), null,
                    "ISIN " + holding.isin() + " is not on file; confirm its instrument at " + InstrumentAliasService.CONFIRMATION_ROUTE,
                    SkipReason.STOCK_NOT_ON_FILE));
            return;
        }
        String stockCode = resolved.get();
        BrokerHolding earlier = seen.putIfAbsent(stockCode, holding);
        if (earlier != null) {
            throw FileRefusal.atRow(FileRefusal.Reason.HOLDING_LISTED_TWICE, holding.row(), "Rows " + earlier.row() + " and " + holding.row() + " (ISINs " + earlier.isin()
                    + " and " + holding.isin() + ") both name " + stockCode + " in the registry; the statement holds each once");
        }
        HoldingKey key = new HoldingKey(ctx.userMail().getEmail(), stockCode, ctx.brokerName(), ctx.holder().getId());
        Optional<String> conflict = securityMovementService.earlierEntryConflict(key, ctx.statementDate(), false);
        if (conflict.isPresent()) {
            skipped.add(new SkippedLine(holding.row(), holding.name(), holding.isin(), stockCode, conflict.get(),
                    SkipReason.ALREADY_RECORDED));
            return;
        }
        if (holding.assetType().isEmpty()) {
            skipped.add(new SkippedLine(holding.row(), holding.name(), holding.isin(), stockCode,
                    "The statement does not say whether this is a share or a fund unit; enter its opening by hand", SkipReason.KIND_NOT_STATED));
            return;
        }
        if (holding.averagePrice().isEmpty() && !ctx.allowUnknownCost()) {
            skipped.add(new SkippedLine(holding.row(), holding.name(), holding.isin(), stockCode,
                    "Statement has no average price; pass allowUnknownCost=true to open with unknown cost, or enter by hand",
                    SkipReason.COST_NOT_STATED));
            return;
        }
        openings.add(openHolding(ctx, holding, stockCode));
    }

    private OpeningLine openHolding(OpeningContext ctx, BrokerHolding holding, String stockCode) {
        boolean costUnknown = holding.averagePrice().isEmpty();
        Double totalCost = costUnknown ? null : totalCostOf(holding.averagePrice().get(), holding.quantity());
        CostEvidence evidence = costUnknown ? CostEvidence.UNKNOWN_COST : CostEvidence.STATED_OPENING;
        String movementId = null;
        if (ctx.confirm()) {
            SecurityMovementRequest req = movementRequest(ctx, holding, stockCode, totalCost, costUnknown);
            SecurityMovementResponse recorded = securityMovementService.record(ctx.userMail(), req);
            movementId = recorded.id();
        }
        return new OpeningLine(holding.row(), stockCode, holding.name(), holding.isin(), holding.quantity(),
                totalCost, costUnknown, evidence, AcquisitionDateBound.ON_OR_BEFORE, ctx.acquiredOnOrBefore(), movementId);
    }

    private static SecurityMovementRequest movementRequest(OpeningContext ctx, BrokerHolding holding, String stockCode,
                                                           Double totalCost, boolean costUnknown) {
        return new SecurityMovementRequest(
                ctx.holder().getId(), ctx.brokerName(), holding.assetType().orElseThrow(), stockCode, holding.name(), holding.isin(),
                MovementDirection.CREDIT, MovementReasonCode.OPENING_POSITION, holding.quantity(), ctx.statementDate(),
                null, totalCost, 0.0,
                "Opened from " + ctx.brokerName() + " holdings statement of " + ctx.statementDate(),
                null, null, null,
                ctx.acquiredOnOrBefore(), AcquisitionDateBound.ON_OR_BEFORE, AcquisitionMode.PURCHASE,
                OpeningSource.HOLDINGS_STATEMENT, costUnknown, null);
    }

    private static double totalCostOf(double averagePrice, double quantity) {
        return TMoney.scale(averagePrice * quantity);
    }

    private record OpeningContext(UserMail userMail, BrokerName brokerName, AccountHolderEntity holder,
                                  LocalDate statementDate, LocalDate acquiredOnOrBefore,
                                  boolean confirm, boolean allowUnknownCost) {
    }
}
