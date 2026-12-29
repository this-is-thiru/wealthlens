package com.thiru.wealthlens.portfolio.event.service;

import com.thiru.wealthlens.portfolio.event.dto.CorporateActionResponse;
import com.thiru.wealthlens.portfolio.event.dto.HeldCorporateActionFilter;
import com.thiru.wealthlens.portfolio.event.dto.HeldCorporateActionResponse;
import com.thiru.wealthlens.portfolio.event.dto.enums.CorporateActionType;
import com.thiru.wealthlens.portfolio.event.entity.AppliedCorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionEntity;
import com.thiru.wealthlens.portfolio.event.entity.CorporateActionLegEntity;
import com.thiru.wealthlens.portfolio.event.repository.AppliedCorporateActionRepository;
import com.thiru.wealthlens.portfolio.event.repository.CorporateActionRepository;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingEntry;
import com.thiru.wealthlens.portfolio.holding.service.ledger.HoldingLedger;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.trade.dto.enums.BrokerName;
import com.thiru.wealthlens.portfolio.trade.service.TradeCorporateActions;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The corporate actions on shares a user held, broker by broker, each applied or not yet (W-710). Only actions the app applies to a holding
 * are listed: a dividend, a buyback or a rename leaves no record of being applied, so it would read as waiting for good.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class HeldCorporateActions {

    /** Below this a balance is none: fund units have at most a few decimals. */
    private static final double NO_SHARES = 1e-6;

    private static final Comparator<HeldAction> LATEST_RECORD_FIRST = Comparator
            .comparing((HeldAction held) -> held.action().getRecordDate(), Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(held -> held.action().getId())
            .thenComparing(HeldAction::broker);

    private final HoldingLedger holdingLedger;
    private final CorporateActionRepository corporateActionRepository;
    private final AppliedCorporateActionRepository appliedCorporateActionRepository;
    private final CorporateActionService corporateActionService;
    private final AccountHolders accountHolders;
    private final Clock clock;

    public Page<HeldCorporateActionResponse> list(String email, HeldCorporateActionFilter filter, Pageable pageable) {
        Predicate<CorporateActionEntity> asked = filter.matchingAction();
        Map<HoldingKey, List<HoldingEntry>> histories = historiesOf(holdingLedger.entriesOf(email));
        Map<Application, LocalDateTime> applications = applicationsOf(email);
        List<HeldAction> matching = heldActions(histories, applications).stream()
                .filter(held -> asked.test(held.action()) && held.matches(filter))
                .sorted(LATEST_RECORD_FIRST).toList();
        List<HeldAction> page = matching.stream().skip(pageable.getOffset()).limit(pageable.getPageSize()).toList();
        Map<String, List<CorporateActionLegEntity>> legs = corporateActionService.legsByActionIds(
                page.stream().map(action -> action.action().getId()).distinct().toList());
        Map<String, String> names = accountHolders.names(page.stream().flatMap(action -> action.holderIds().stream()).toList());
        LocalDate today = LocalDate.now(clock);
        return new PageImpl<>(page.stream().map(action -> action.toResponse(legs, names, today)).toList(), pageable, matching.size());
    }

    private List<HeldAction> heldActions(Map<HoldingKey, List<HoldingEntry>> histories, Map<Application, LocalDateTime> applications) {
        if (histories.isEmpty()) {
            return List.of();
        }
        Map<String, List<CorporateActionEntity>> actionsByStock = corporateActionRepository
                .findByStockCodeIn(histories.keySet().stream().map(HoldingKey::stockCode).collect(Collectors.toSet())).stream()
                .filter(action -> CorporateActionType.FILTERABLE_CORPORATE_ACTIONS.contains(action.getType()))
                .collect(Collectors.groupingBy(CorporateActionEntity::getStockCode));
        Map<Application, HeldAction> held = new HashMap<>();
        histories.forEach((key, entries) -> {
            BrokerName broker = key.brokerName();
            List<CorporateActionEntity> actions = actionsByStock.getOrDefault(key.stockCode(), List.of());
            actions.stream()
                    .filter(action -> mayHaveHeld(key, entries, action, appliedBefore(action, actions, broker, applications)))
                    .forEach(action -> held.computeIfAbsent(new Application(action.getId(), broker),
                            at -> new HeldAction(action, broker, new HashSet<>(), Optional.ofNullable(applications.get(at))))
                            .holderIds().add(key.accountHolderId()));
        });
        return List.copyOf(held.values());
    }

    /**
     * Whether shares were there when the action fell due. The entries add up to the holding only while no earlier action was applied: a split
     * multiplies the shares and leaves no entry. After one, shares that came in are enough, so an action still to apply is never hidden.
     */
    private static boolean mayHaveHeld(HoldingKey key, List<HoldingEntry> entries, CorporateActionEntity action, boolean anEarlierOneApplied) {
        LocalDate due = TradeCorporateActions.boundaryOf(action);
        List<Double> changes = entries.stream().filter(entry -> entry.date() != null && entry.date().isBefore(due))
                .map(entry -> entry.quantityChange(key)).toList();
        return anEarlierOneApplied ? changes.stream().anyMatch(change -> change > 0)
                : changes.stream().mapToDouble(Double::doubleValue).sum() > NO_SHARES;
    }

    private static boolean appliedBefore(CorporateActionEntity action, List<CorporateActionEntity> actions, BrokerName broker,
                                         Map<Application, LocalDateTime> applications) {
        LocalDate due = TradeCorporateActions.boundaryOf(action);
        return actions.stream().anyMatch(other -> !other.getId().equals(action.getId())
                && !TradeCorporateActions.boundaryOf(other).isAfter(due)
                && applications.containsKey(new Application(other.getId(), broker)));
    }

    private static Map<HoldingKey, List<HoldingEntry>> historiesOf(Collection<HoldingEntry> entries) {
        Map<HoldingKey, List<HoldingEntry>> histories = new HashMap<>();
        entries.forEach(entry -> keysOf(entry).forEach(key -> histories.computeIfAbsent(key, _ -> new ArrayList<>()).add(entry)));
        return histories;
    }

    private static Set<HoldingKey> keysOf(HoldingEntry entry) {
        return switch (entry) {
            case HoldingEntry.Trade(var row, _) -> Set.of(HoldingKey.of(row));
            case HoldingEntry.Movement(var row) -> Set.of(HoldingKey.of(row));
            case HoldingEntry.Transfer(var row) -> Stream.of(row.getFromBroker(), row.getToBroker())
                    .map(broker -> new HoldingKey(row.getEmail(), row.getStockCode(), broker, row.getAccountHolderId()))
                    .collect(Collectors.toSet());
        };
    }

    /** An action is applied for a broker at once, for every holder there; a later run for a new holder moves its day on. */
    private Map<Application, LocalDateTime> applicationsOf(String email) {
        return appliedCorporateActionRepository.findByEmail(email).stream().collect(Collectors.toMap(
                row -> new Application(row.getCorporateActionId(), row.getBrokerName()), AppliedCorporateActionEntity::getAppliedAt,
                (one, other) -> one.isAfter(other) ? one : other));
    }

    private record Application(String actionId, BrokerName broker) {
    }

    /** @param holderIds whose shares it fell on at the broker */
    private record HeldAction(CorporateActionEntity action, BrokerName broker, Set<String> holderIds, Optional<LocalDateTime> appliedAt) {

        private boolean matches(HeldCorporateActionFilter filter) {
            return filter.matchesHolding(broker, holderIds, appliedAt.isPresent());
        }

        private HeldCorporateActionResponse toResponse(Map<String, List<CorporateActionLegEntity>> legs, Map<String, String> names, LocalDate today) {
            List<HeldCorporateActionResponse.Holder> holders = holderIds.stream()
                    .map(id -> new HeldCorporateActionResponse.Holder(id, names.get(id)))
                    .sorted(Comparator.comparing(HeldCorporateActionResponse.Holder::accountHolderName,
                            Comparator.nullsLast(Comparator.naturalOrder())))
                    .toList();
            return new HeldCorporateActionResponse(CorporateActionResponse.from(action, legs.getOrDefault(action.getId(), List.of())),
                    broker, holders, appliedAt.orElse(null), TradeCorporateActions.boundaryOf(action).isAfter(today));
        }
    }
}
