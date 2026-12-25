package com.thiru.wealthlens.portfolio.trade.service.intake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.importing.service.intake.ImportFileReads;
import com.thiru.wealthlens.portfolio.trade.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.trade.dto.enums.TransactionType;
import com.thiru.wealthlens.portfolio.trade.entity.PendingTradeEntity;
import com.thiru.wealthlens.portfolio.trade.service.HeldTradeService;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** W-585 (D-1431 C1 – C3): AlreadySettled guards BY_HAND, UPLOAD and BROKER_IMPORT. */
@ExtendWith(MockitoExtension.class)
class AlreadySettledTest {

    private static final UserMail USER = UserMail.from("tender@example.com");

    @Mock
    private HeldTradeService heldTradeService;

    @Mock
    private ImportFileReads importFileReads;

    private AlreadySettled check;

    @BeforeEach
    void setUp() {
        check = new AlreadySettled(heldTradeService);
    }

    @Test
    void examine_whenByHandKeyIsAlreadySettled_stopsBeforeInsideTenderWindow() {
        // Given — W-585 test 1 / bite: a settled BY_HAND key inside a buyback window must stop at AlreadySettled
        AssetRequest request = sellRequest("tender-reimport-1");
        when(heldTradeService.pendingForKey(USER, "tender-reimport-1")).thenReturn(Optional.empty());
        when(heldTradeService.isSettled(USER, "tender-reimport-1")).thenReturn(true);
        TradeIntake intake = new TradeIntake(List.of(check, new InsideTenderWindow(importFileReads, heldTradeService)));

        // When
        IntakeVerdict verdict = intake.admit(new IncomingTrade(USER, request, IntakeRoute.BY_HAND));

        // Then — stops as AlreadySettled without reaching InsideTenderWindow
        assertThat(verdict).isEqualTo(new IntakeVerdict.AlreadySettled());
        verifyNoInteractions(importFileReads);
    }

    @Test
    void examine_whenByHandKeyIsStillPending_returnsHeldNamingTheRowAndResolutionRoute() {
        // Given — W-585 C2 / test 3: key still PENDING answers held with the first row's id
        PendingTradeEntity pending = new PendingTradeEntity();
        pending.setId("pending-row-1");
        pending.setReason("Sale inside buyback window 2024-03-06 – 2024-03-20");
        when(heldTradeService.pendingForKey(USER, "tender-pending-1")).thenReturn(Optional.of(pending));

        // When
        Optional<IntakeVerdict> verdict = check.examine(
                new IncomingTrade(USER, sellRequest("tender-pending-1"), IntakeRoute.BY_HAND));

        // Then
        assertThat(verdict).contains(new IntakeVerdict.Held(
                "Held for your answer, not recorded: Sale inside buyback window 2024-03-06 – 2024-03-20;"
                        + " answer it at POST /api/v1/me/portfolio/pending-trades/pending-row-1/resolution"));
    }

    @Test
    void examine_whenByHandKeyWasAnsweredNotATrade_saysItWasAnsweredNotRecorded() {
        // Given — W-585 review: a key answered SAME_TRADE or NOT_A_TRADE keeps the answer hand entry gave before
        when(heldTradeService.pendingForKey(USER, "tender-zero-1")).thenReturn(Optional.empty());
        when(heldTradeService.isAnsweredSameTrade(USER, "tender-zero-1")).thenReturn(true);

        // When
        Optional<IntakeVerdict> verdict = check.examine(new IncomingTrade(USER, sellRequest("tender-zero-1"), IntakeRoute.BY_HAND));

        // Then
        assertThat(verdict).contains(new IntakeVerdict.Held(
                "Already held for your answer, or answered as a trade already recorded (GET /api/v1/me/portfolio/pending-trades)"));
    }

    @Test
    void examine_whenUploadKeyIsSettled_returnsAlreadySettled() {
        // Given — W-585 C1 / test 4: UPLOAD asks isSettled (covers recorded keys, not only isAnsweredSameTrade)
        when(heldTradeService.isSettled(USER, "upload-trade:abc:1")).thenReturn(true);

        // When
        Optional<IntakeVerdict> verdict = check.examine(
                new IncomingTrade(USER, sellRequest("upload-trade:abc:1"), IntakeRoute.UPLOAD));

        // Then
        assertThat(verdict).contains(new IntakeVerdict.AlreadySettled());
        verify(heldTradeService).isSettled(USER, "upload-trade:abc:1");
    }

    @Test
    void examine_whenByHandKeyWasNeverSeen_returnsEmpty() {
        // Given — W-585 test 5: unseen key passes through
        when(heldTradeService.pendingForKey(USER, "fresh-key-1")).thenReturn(Optional.empty());
        when(heldTradeService.isSettled(USER, "fresh-key-1")).thenReturn(false);

        // When
        Optional<IntakeVerdict> verdict = check.examine(
                new IncomingTrade(USER, sellRequest("fresh-key-1"), IntakeRoute.BY_HAND));

        // Then
        assertThat(verdict).isEmpty();
    }

    @Test
    void examine_whenTradeCarriesNoKey_returnsEmptyWithoutQuerying() {
        // Given — W-585 C3: a trade without a key is unaffected
        AssetRequest request = sellRequest(null);

        // When
        Optional<IntakeVerdict> verdict = check.examine(new IncomingTrade(USER, request, IntakeRoute.BY_HAND));

        // Then
        assertThat(verdict).isEmpty();
        verifyNoInteractions(heldTradeService);
    }

    private static AssetRequest sellRequest(String idempotencyKey) {
        AssetRequest request = new AssetRequest();
        request.setStockCode("BAJAJ");
        request.setTransactionType(TransactionType.SELL);
        request.setTransactionDate(LocalDate.of(2024, 3, 19));
        request.setIdempotencyKey(idempotencyKey);
        return request;
    }
}
