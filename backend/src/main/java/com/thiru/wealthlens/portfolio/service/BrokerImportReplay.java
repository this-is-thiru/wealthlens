package com.thiru.wealthlens.portfolio.service;

import com.thiru.wealthlens.brokercharges.entity.UserChargeEntity;
import com.thiru.wealthlens.brokercharges.service.UserChargeService;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.dto.context.BuyContext;
import com.thiru.wealthlens.portfolio.dto.context.ProfitLossContext;
import com.thiru.wealthlens.portfolio.dto.context.TransactionRecord;
import com.thiru.wealthlens.portfolio.dto.enums.TradeFlow;
import com.thiru.wealthlens.portfolio.dto.enums.TradeNature;
import com.thiru.wealthlens.portfolio.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.entity.AssetEntity;
import com.thiru.wealthlens.portfolio.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.repository.TransactionRepository;
import com.thiru.wealthlens.portfolio.service.BrokerTradebookImport.ImportedRow;
import com.thiru.wealthlens.portfolio.service.BrokerTradebookImport.RowOutcome;
import com.thiru.wealthlens.portfolio.service.ProfitAndLossService.ImportedCharge;
import com.thiru.wealthlens.portfolio.service.intake.IncomingTrade;
import com.thiru.wealthlens.portfolio.service.intake.IntakeRoute;
import com.thiru.wealthlens.portfolio.service.intake.IntakeVerdict;
import com.thiru.wealthlens.portfolio.service.intake.TradeIntake;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingEntries;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuild;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuildDryRun;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuildDryRun.ActionHistory;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingRebuildDryRun.FamilyReplay;
import com.thiru.wealthlens.portfolio.service.rebuild.HoldingReplay;
import com.thiru.wealthlens.portfolio.service.rebuild.LateTradeRebuild;
import com.thiru.wealthlens.portfolio.service.rebuild.ReplayedHolding;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Stages regular delivery trades so the holding is written once from its priced replay. */
@Component
@RequiredArgsConstructor
class BrokerImportReplay {

    private final HoldingKeyLock holdingKeyLock;
    private final HoldingRebuildDryRun dryRun;
    private final HoldingRebuild rebuild;
    private final AccountHolders accountHolders;
    private final TradeIntake tradeIntake;
    private final TemporaryTransactionService temporaryTransactions;
    private final TransactionService transactionService;
    private final TransactionRepository transactionRepository;
    private final ChargeRecordingGateway chargeRecording;
    private final UserChargeService userCharges;
    private final ProfitAndLossService profitAndLoss;
    private final LateTradeRebuild lateTradeRebuild;

    static boolean canStage(ImportedRow row) {
        double quantity = row.request().getQuantity();
        return row.request().getTradeNature() != TradeNature.INTRADAY && row.trade().unitDecimals() == null
                && quantity == Math.rint(quantity);
    }

    Map<RowOutcome, Integer> record(UserMail userMail, HoldingKey key, List<ImportedRow> rows) {
        holdingKeyLock.holdFor(key);
        ActionHistory history = dryRun.importHistory(key);
        requireReplayable(userMail, history, rows);
        Map<String, AssetRequest> staged;
        try {
            staged = stage(userMail, rows);
        } catch (IllegalArgumentException refused) {
            throw new ReplayUnavailable(refused.getMessage());
        }
        if (staged.isEmpty()) {
            return Map.of(RowOutcome.REPEATED, rows.size());
        }

        List<TransactionEntity> trades = transactionRepository.findRecordedInTradeOrder(key.email()).stream()
                .filter(trade -> key.equals(HoldingKey.of(trade))).toList();
        HoldingEntries unpriced = new HoldingEntries(trades, history.entries().chargesByTransactionId(), List.of());
        ReplayedHolding allocations = HoldingReplay.replay(unpriced);
        if (!allocations.refusedSales().isEmpty()) {
            throw new ReplayUnavailable("the replay could not match every sale");
        }
        List<ImportedCharge> priced = price(userMail, trades, staged, allocations);
        Map<String, UserChargeEntity> charges = new HashMap<>(history.entries().chargesByTransactionId());
        charges.putAll(userCharges.findForTransactions(key.email(), staged.keySet()));
        FamilyReplay replay = dryRun.importedReplay(history, new HoldingEntries(trades, charges, List.of()));
        HoldingRebuild.refusalOf(replay).ifPresent(refusal -> {
            throw new ReplayUnavailable(refusal.reason());
        });
        restoreLotMetadata(replay, staged);
        rebuild.applyImport(key, replay);
        profitAndLoss.recordImportedCharges(userMail, priced);
        return Map.of(RowOutcome.RECORDED, staged.size(), RowOutcome.REPEATED, rows.size() - staged.size());
    }

    private void requireReplayable(UserMail userMail, ActionHistory history, List<ImportedRow> rows) {
        HoldingEntries entries = history.entries();
        FamilyReplay current = history.current();
        if (HoldingRebuild.refusalOf(current).isPresent() || current.family().size() != 1 || !current.differences().isEmpty()
                || !entries.actions().isEmpty() || !entries.movements().isEmpty() || !entries.custodyTransfers().isEmpty()) {
            throw new ReplayUnavailable("the existing holding requires its current trade path");
        }
        LocalDate first = rows.getFirst().request().getTransactionDate();
        if (!entries.trades().isEmpty() && entries.trades().getLast().getTransactionDate().isAfter(first)) {
            throw new ReplayUnavailable("a late trade can change which lots an existing sale used");
        }
        HoldingKey key = history.key();
        LocalDate last = rows.getLast().request().getTransactionDate();
        if (lateTradeRebuild.hasPerformedActionAfter(userMail, key, first)
                || !temporaryTransactions.dueActions(userMail, key.stockCode(), last, key.brokerName()).isEmpty()) {
            throw new ReplayUnavailable("the import crosses a corporate action");
        }
    }

    private Map<String, AssetRequest> stage(UserMail userMail, List<ImportedRow> rows) {
        Map<String, AssetRequest> staged = new HashMap<>();
        for (ImportedRow row : rows) {
            AssetRequest request = TradeCollisionRetry.copyOf(row.request());
            accountHolders.apply(userMail.getEmail(), request);
            IntakeVerdict verdict = tradeIntake.admit(new IncomingTrade(userMail, request, IntakeRoute.BROKER_IMPORT, row.fileRow()));
            if (verdict instanceof IntakeVerdict.Held) {
                throw new ReplayUnavailable("the import must hold a row for an answer");
            }
            if (verdict instanceof IntakeVerdict.Admitted) {
                TransactionRecord transaction = transactionService.recordTransaction(userMail, request, TradeFlow.V2);
                if (!transaction.replay()) {
                    staged.put(transaction.transactionId(), request);
                }
            }
        }
        return staged;
    }

    private List<ImportedCharge> price(UserMail userMail, List<TransactionEntity> trades, Map<String, AssetRequest> staged,
                                    ReplayedHolding allocations) {
        List<ImportedCharge> priced = new ArrayList<>();
        for (TransactionEntity trade : trades) {
            String id = trade.getId();
            AssetRequest request = staged.get(id);
            if (request == null) {
                continue;
            }
            ProfitLossContext context = request.getTransactionType() == TransactionType.BUY ? PortfolioService.buyContext(id, request)
                    : PortfolioService.toProfitLossContext(request, allocations.rowsBySale().get(id).stream()
                            .map(row -> new BuyContext(row.getBuyQuantity(), row.getBuyDate(), row.getCorporateActionAdjustedBuyPrice(),
                                    Optional.ofNullable(row.getAssetType()))).toList(), id);
            priced.add(new ImportedCharge(context, chargeRecording.record(userMail, context)));
        }
        return priced;
    }

    private static void restoreLotMetadata(FamilyReplay replay, Map<String, AssetRequest> staged) {
        Map<String, AssetEntity> priorLots = new HashMap<>();
        for (AssetEntity lot : replay.storedLots()) {
            lot.getBuyTransactionIds().forEach(id -> priorLots.put(id, lot));
        }
        for (AssetEntity lot : replay.replayed().lots()) {
            AssetRequest request = staged.get(lot.getId());
            AssetEntity source = request != null ? request.asAsset() : priorLots.get(lot.getId());
            if (source != null) {
                lot.setOrderId(source.getOrderId());
                lot.setOrderTimeQuantities(source.getOrderTimeQuantities());
                lot.setTimezoneId(source.getTimezoneId());
                lot.setComment(source.getComment());
            }
        }
    }

    static final class ReplayUnavailable extends RuntimeException {
        ReplayUnavailable(String reason) {
            super(reason);
        }
    }
}
