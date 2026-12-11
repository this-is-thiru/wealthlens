package com.thiru.wealthlens.portfolio.service.intake;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.portfolio.config.TradeExchangeProperties;
import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.service.HeldTradeService;
import com.thiru.wealthlens.portfolio.service.InstrumentAliasService;
import com.thiru.wealthlens.portfolio.service.StockRenameService;
import com.thiru.wealthlens.portfolio.service.TemporaryTransactionService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.annotation.AnnotationAwareOrderComparator;

@ExtendWith(MockitoExtension.class)
class TradeIntakeTest {

    private static final IncomingTrade BY_HAND_TRADE = new IncomingTrade(UserMail.from("test@example.com"), new AssetRequest(),
            IntakeRoute.BY_HAND);

    @Mock
    private HeldTradeService heldTradeService;
    @Mock
    private TemporaryTransactionService temporaryTransactionService;
    @Mock
    private StockRenameService stockRenameService;
    @Mock
    private TradeExchangeProperties tradeExchangeProperties;
    @Mock
    private InstrumentAliasService instrumentAliasService;

    /** Each route's checks in the order Spring injects them (plans/W-540a.md, plans/W-540b3.md). */
    @Test
    void guards_whenOrderedAsSpringInjectsThem_eachRouteKeepsItsOrderFromBeforeTheIntake() {
        // Given: the five checks, sorted as Spring sorts an injected list
        List<IntakeCheck> checks = new ArrayList<>(List.of(new CorporateActionDue(temporaryTransactionService),
                new ResemblesRecorded(heldTradeService), new TradeValidity(stockRenameService, tradeExchangeProperties,
                        Clock.systemUTC(), instrumentAliasService), new WaitingBehind(heldTradeService),
                new AlreadySettled(heldTradeService)));
        AnnotationAwareOrderComparator.sort(checks);

        // When
        Map<IntakeRoute, List<String>> byRoute = new EnumMap<>(IntakeRoute.class);
        for (IntakeRoute route : IntakeRoute.values()) {
            byRoute.put(route, checks.stream().filter(check -> check.guards(route)).map(check -> check.getClass().getSimpleName())
                    .toList());
        }

        // Then
        assertThat(byRoute).containsExactlyInAnyOrderEntriesOf(Map.of(
                IntakeRoute.BY_HAND, List.of("WaitingBehind", "TradeValidity", "ResemblesRecorded", "CorporateActionDue"),
                IntakeRoute.BROKER_IMPORT, List.of("AlreadySettled", "WaitingBehind", "TradeValidity", "ResemblesRecorded", "CorporateActionDue"),
                IntakeRoute.UPLOAD, List.of("AlreadySettled", "WaitingBehind", "TradeValidity", "ResemblesRecorded", "CorporateActionDue"),
                IntakeRoute.REDRIVE, List.of("TradeValidity", "CorporateActionDue"),
                IntakeRoute.HELD_RELEASE, List.of("TradeValidity", "CorporateActionDue")));
    }

    @Test
    void admit_whenACheckStopsTheTrade_laterChecksAreNotAsked() {
        // Given
        StubCheck later = new StubCheck(true, Optional.empty());
        TradeIntake intake = new TradeIntake(List.of(new StubCheck(true, Optional.of(new IntakeVerdict.Held("held"))), later));

        // When
        IntakeVerdict verdict = intake.admit(BY_HAND_TRADE);

        // Then
        assertThat(verdict).isEqualTo(new IntakeVerdict.Held("held"));
        assertThat(later.asked).isZero();
    }

    @Test
    void admit_whenACheckDoesNotGuardTheRoute_itIsNotAsked() {
        // Given
        StubCheck other = new StubCheck(false, Optional.of(new IntakeVerdict.Held("other route")));
        TradeIntake intake = new TradeIntake(List.of(other));

        // When
        IntakeVerdict verdict = intake.admit(BY_HAND_TRADE);

        // Then
        assertThat(verdict).isEqualTo(new IntakeVerdict.Admitted());
        assertThat(other.asked).isZero();
    }

    @Test
    void admit_whenNoCheckStopsTheTrade_admitsIt() {
        // Given
        StubCheck first = new StubCheck(true, Optional.empty());
        StubCheck second = new StubCheck(true, Optional.empty());
        TradeIntake intake = new TradeIntake(List.of(first, second));

        // When
        IntakeVerdict verdict = intake.admit(BY_HAND_TRADE);

        // Then
        assertThat(verdict).isEqualTo(new IntakeVerdict.Admitted());
        assertThat(first.asked).isEqualTo(1);
        assertThat(second.asked).isEqualTo(1);
    }

    private static final class StubCheck implements IntakeCheck {

        private final boolean guardsEveryRoute;
        private final Optional<IntakeVerdict> verdict;
        private int asked;

        private StubCheck(boolean guardsEveryRoute, Optional<IntakeVerdict> verdict) {
            this.guardsEveryRoute = guardsEveryRoute;
            this.verdict = verdict;
        }

        @Override
        public boolean guards(IntakeRoute route) {
            return guardsEveryRoute;
        }

        @Override
        public Optional<IntakeVerdict> examine(IncomingTrade trade) {
            asked++;
            return verdict;
        }
    }
}
