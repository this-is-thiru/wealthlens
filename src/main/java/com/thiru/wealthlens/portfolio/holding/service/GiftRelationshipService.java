package com.thiru.wealthlens.portfolio.holding.service;

import com.thiru.wealthlens.portfolio.holding.dto.EntryRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.HoldingCorrected;
import com.thiru.wealthlens.portfolio.holding.dto.SecurityMovementResponse;
import com.thiru.wealthlens.portfolio.holding.dto.enums.EntryRefusalReason;
import com.thiru.wealthlens.portfolio.holding.dto.enums.GiftRelationship;
import com.thiru.wealthlens.portfolio.holding.dto.enums.MovementDirection;
import com.thiru.wealthlens.portfolio.holding.entity.SecurityMovementEntity;
import com.thiru.wealthlens.portfolio.holding.repository.SecurityMovementRepository;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKey;
import com.thiru.wealthlens.portfolio.holding.service.rebuild.HoldingKeyLock;
import com.thiru.wealthlens.portfolio.trade.repository.TradeOutcomeRepository;
import com.thiru.wealthlens.portfolio.trade.service.SaleSourceLinks;
import com.thiru.wealthlens.shared.util.time.FinancialYear;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Records what the receiver of a gift was to its giver, on every entry the gift made (W-968); no holding or price changes. */
@Service
@Transactional
@RequiredArgsConstructor
public class GiftRelationshipService {

    private final SecurityMovementRepository securityMovementRepository;
    private final TradeOutcomeRepository tradeOutcomeRepository;
    private final SaleSourceLinks saleSourceLinks;
    private final HoldingKeyLock holdingKeyLock;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * States it on the gift {@code id} is a half of. Sales kept before a sale named its purchase are traced first, so their tax moves too.
     *
     * @throws IllegalArgumentException unless {@code id} is the user's live gift from one account holder to another
     */
    public SecurityMovementResponse state(String email, String id, GiftRelationship relationship) {
        SecurityMovementEntity named = securityMovementRepository.findByEmailAndIdInAndVoidedFalse(email, List.of(id)).stream().findFirst()
                .orElseThrow(() -> EntryRefusal.of(EntryRefusalReason.NOT_ON_FILE, "No security movement found with id: " + id));
        if (named.getCounterpartyHolderId() == null) {
            throw EntryRefusal.of(EntryRefusalReason.NOT_A_GIFT_BETWEEN_HOLDERS, "Only a gift from one account holder to another takes this answer");
        }
        List<SecurityMovementEntity> halves = halvesOf(email, named);
        List<HoldingKey> received = halves.stream().filter(half -> half.getDirection() == MovementDirection.CREDIT).map(HoldingKey::of)
                .distinct().flatMap(key -> saleSourceLinks.holdingsToTrace(key).stream()).distinct().sorted(HoldingKey.READING_ORDER).toList();
        received.forEach(holdingKeyLock::holdFor);
        saleSourceLinks.trace(received);
        halves.forEach(half -> half.setReceiverRelationship(relationship));
        securityMovementRepository.saveAll(halves);
        publishChangedYears(email, id, named, received);
        return SecurityMovementResponse.from(named);
    }

    private List<SecurityMovementEntity> halvesOf(String email, SecurityMovementEntity named) {
        String giftId = Optional.ofNullable(named.getCounterpartyMovementId()).orElse(named.getId());
        List<SecurityMovementEntity> halves = Stream.of(List.of(named),
                        securityMovementRepository.findByEmailAndIdInAndVoidedFalse(email, List.of(giftId)),
                        securityMovementRepository.findByEmailAndCounterpartyMovementIdInAndDirectionAndVoidedFalse(email, List.of(giftId),
                                MovementDirection.CREDIT))
                .flatMap(List::stream).distinct().toList();
        if (halves.stream().noneMatch(half -> half.getDirection() == MovementDirection.CREDIT)) {
            throw EntryRefusal.of(EntryRefusalReason.GIFT_HALF_MISSING, "State it on the receiver's entry of this gift");
        }
        return halves;
    }

    private void publishChangedYears(String email, String id, SecurityMovementEntity named, List<HoldingKey> received) {
        List<String> years = received.stream().map(HoldingKey::accountHolderId).distinct()
                .flatMap(holder -> tradeOutcomeRepository.saleDatesForShare(email, holder, named.getStockCode()).stream())
                .map(day -> FinancialYear.containing(day).label()).distinct().toList();
        if (!years.isEmpty()) {
            Stream.of(named.getAccountHolderId(), named.getCounterpartyHolderId())
                    .forEach(holder -> eventPublisher.publishEvent(new HoldingCorrected(email, holder, id, years)));
        }
    }
}
