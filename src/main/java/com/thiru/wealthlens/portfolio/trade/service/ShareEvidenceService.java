package com.thiru.wealthlens.portfolio.trade.service;

import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrected;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AcquisitionDateBound;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.instrument.dto.enums.InstrumentKind;
import com.thiru.wealthlens.portfolio.instrument.service.InstrumentService;
import com.thiru.wealthlens.portfolio.trade.dto.RecordedShareEvidence;
import com.thiru.wealthlens.portfolio.trade.dto.ShareEvidence;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.TransactionEntity;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.util.collection.TJsonMapper;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Keeps an election on its source through replays, without changing prices or holdings. */
@Service
@Transactional
@RequiredArgsConstructor
public class ShareEvidenceService {
    private final HoldingLedger ledger;
    private final HoldingKeyLock locks;
    private final EntityManager entities;
    private final InstrumentService instruments;
    private final TradeOutcomeRepository outcomes;
    private final SaleSourceLinks saleSourceLinks;
    private final ApplicationEventPublisher events;

    public RecordedShareEvidence record(String email, String id, ShareEvidence evidence) {
        HoldingEntry entry = ledger.entryOf(email, id).orElseThrow(() -> new BadRequestException("No such live entry"));
        HoldingKey key = switch (entry) {
            case HoldingEntry.Trade trade -> HoldingKey.of(trade.row());
            case HoldingEntry.Movement movement -> HoldingKey.of(movement.row());
            case HoldingEntry.Transfer transfer -> throw new BadRequestException("State the choice on the original acquisition");
        };
        List<HoldingKey> holdings = evidence.acquisition() == null ? List.of(key) : saleSourceLinks.holdingsToTrace(key);
        holdings.forEach(locks::holdFor);
        String json = TJsonMapper.writeValueAsString(evidence);
        boolean changed = switch (entry) {
            case HoldingEntry.Trade trade -> writeTrade(key, trade.row(), evidence, json);
            case HoldingEntry.Movement movement -> writeCredit(key, movement.row(), evidence, json);
            case HoldingEntry.Transfer transfer -> throw new IllegalStateException("Unexpected custody transfer");
        };
        if (!instruments.kindOf(key.stockCode()).equals(Optional.of(InstrumentKind.COMPANY_SHARE))) {
            throw new BadRequestException("Share evidence requires a registered company share");
        }
        SaleSourceLinks.Trace trace = evidence.acquisition() == null ? new SaleSourceLinks.Trace(false, List.of())
                : saleSourceLinks.trace(holdings);
        if (changed || trace.linked()) {
            List<String> years = outcomes.saleDatesForShare(email, key.accountHolderId(), key.stockCode()).stream()
                    .map(day -> FinancialYear.containing(day).label()).distinct().toList();
            events.publishEvent(new HoldingCorrected(email, key.accountHolderId(), id, years));
        }
        return RecordedShareEvidence.of(evidence, trace.notTraced());
    }

    private boolean writeTrade(HoldingKey key, TransactionEntity trade, ShareEvidence evidence, String json) {
        entities.refresh(trade, LockModeType.PESSIMISTIC_WRITE);
        if (!key.equals(HoldingKey.of(trade)) || trade.getVoidedAt() != null || trade.getCorporateActionType() != null) {
            throw new BadRequestException("A live trade in the original holding is required");
        }
        if (evidence.offer() != null) {
            if (trade.getTransactionType() != TransactionType.SELL || !trade.getTransactionDate().equals(evidence.offer().transferredOn())) {
                throw new BadRequestException("An IPO offer must name the recorded sale date");
            }
            if (evidence.offer().valuePerUnitRupees().compareTo(BigDecimal.valueOf(trade.getPrice())) > 0) {
                throw new BadRequestException("The transfer value exceeds the sale price. Deemed proceeds are not supported");
            }
        } else if (trade.getTransactionType() != TransactionType.BUY || evidence.acquisition().receivedOn() != null
                || !trade.getTransactionDate().equals(evidence.acquisition().acquiredOn())) {
            throw new BadRequestException("A purchase election must name the recorded purchase date");
        }
        if (json.equals(trade.getShareEvidenceJson())) {
            return false;
        }
        trade.setShareEvidenceJson(json);
        return true;
    }

    private boolean writeCredit(HoldingKey key, SecurityMovementEntity credit, ShareEvidence evidence, String json) {
        entities.refresh(credit, LockModeType.PESSIMISTIC_WRITE);
        ShareEvidence.AcquisitionHistory history = evidence.acquisition();
        if (!key.equals(HoldingKey.of(credit)) || credit.isVoided() || credit.getDirection() != MovementDirection.CREDIT || history == null) {
            throw new BadRequestException("A live acquisition credit is required");
        }
        requireHistory(credit, history);
        if (json.equals(credit.getShareEvidenceJson())) {
            return false;
        }
        credit.setShareEvidenceJson(json);
        return true;
    }

    private static void requireHistory(SecurityMovementEntity credit, ShareEvidence.AcquisitionHistory history) {
        LocalDate original = switch (credit.getReasonCode()) {
            case GIFT, FAMILY_TRANSFER -> {
                if (!credit.getMovementDate().equals(history.receivedOn())) {
                    throw new BadRequestException("The recipient date must match the gift credit");
                }
                yield credit.getPreviousOwnerAcquisitionDate();
            }
            case ESOP_CREDIT -> credit.getAllotmentOrTransferDate();
            case OPENING_POSITION -> {
                if (credit.getAcquisitionDateBound() != AcquisitionDateBound.EXACT) {
                    throw new BadRequestException("The opening position needs an exact acquisition date");
                }
                yield credit.getAcquisitionDate();
            }
            default -> throw new BadRequestException("This credit cannot support an acquisition election");
        };
        if (!history.acquiredOn().equals(original) || (history.receivedOn() != null && history.receivedOn().isAfter(credit.getMovementDate()))) {
            throw new BadRequestException("The acquisition history conflicts with the recorded credit");
        }
    }
}
