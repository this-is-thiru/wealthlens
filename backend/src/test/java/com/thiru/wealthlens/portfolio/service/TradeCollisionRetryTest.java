package com.thiru.wealthlens.portfolio.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.dto.AssetRequest;
import com.thiru.wealthlens.portfolio.entity.ProfitAndLossEntity;
import com.thiru.wealthlens.shared.dto.user.UserMail;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.exception.TradeCollisionException;
import java.io.IOException;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

@ExtendWith(MockitoExtension.class)
class TradeCollisionRetryTest {

    private static final UserMail USER = UserMail.from("retry@example.com");

    @Mock
    private PortfolioService portfolioService;

    @InjectMocks
    private TradeCollisionRetry tradeCollisionRetry;

    @Test
    void addTransactionV2_whenTheFirstAttemptCollides_recordsOnTheSecond() {
        // Given — one collision, then success
        when(portfolioService.addTransactionV2(eq(USER), any(), anyList()))
                .thenThrow(collision())
                .thenReturn("Stock buy added to portfolio");

        // When
        String answer = tradeCollisionRetry.addTransactionV2(USER, request());

        // Then
        assertEquals("Stock buy added to portfolio", answer);
        verify(portfolioService, times(2)).addTransactionV2(eq(USER), any(), anyList());
    }

    @Test
    void addTransactionV2_whenEveryAttemptCollides_answersThatTheTradeWasNotRecorded() {
        // Given — every attempt collides: the first and five more
        ObjectOptimisticLockingFailureException collision = collision();
        when(portfolioService.addTransactionV2(eq(USER), any(), anyList())).thenThrow(collision);

        // When
        TradeCollisionException refused =
                assertThrows(TradeCollisionException.class, () -> tradeCollisionRetry.addTransactionV2(USER, request()));

        // Then
        assertEquals(TradeCollisionRetry.NOT_RECORDED, refused.getMessage());
        verify(portfolioService, times(6)).addTransactionV2(eq(USER), any(), anyList());
    }

    @Test
    void addTransactionV2_whenTheFailureIsNotACollision_answersItAtOnce() {
        // Given — the caller's mistake
        BadRequestException mistake = new BadRequestException("Quantity must be greater than zero, but was: 0.0");
        when(portfolioService.addTransactionV2(eq(USER), any(), anyList())).thenThrow(mistake);

        // When
        BadRequestException answered =
                assertThrows(BadRequestException.class, () -> tradeCollisionRetry.addTransactionV2(USER, request()));

        // Then — the same failure, one attempt
        assertSame(mistake, answered);
        verify(portfolioService, times(1)).addTransactionV2(eq(USER), any(), anyList());
    }

    @Test
    void addTransactionV2_whenRetried_givesEachAttemptItsOwnCopyOfTheRequest() {
        // Given — the first attempt changes the request it is given, then collides
        List<AssetRequest> seen = new ArrayList<>();
        when(portfolioService.addTransactionV2(eq(USER), any(), anyList())).thenAnswer(call -> {
            AssetRequest given = call.getArgument(1);
            seen.add(given);
            if (seen.size() == 1) {
                given.setTempTransactionId("changed by the first attempt");
                throw collision();
            }
            return "Stock buy added to portfolio";
        });
        AssetRequest original = request();

        // When
        tradeCollisionRetry.addTransactionV2(USER, original);

        // Then — two distinct copies; the second, and the original, unchanged
        assertEquals(2, seen.size());
        assertNotSame(original, seen.get(0));
        assertNotSame(seen.get(0), seen.get(1));
        assertEquals(null, seen.get(1).getTempTransactionId());
        assertEquals(null, original.getTempTransactionId());
        assertThat(seen.get(1).getQuantity()).isEqualTo(10.0);
    }

    @Test
    void addImportedTradeV2_whenTheRequestCarriesAnExecutionTime_givesTheAttemptACopyKeepingIt() {
        // Given — a tradebook row's time, which the request hides from API callers (W-466)
        AssetRequest imported = request();
        imported.setOrderExecutionDateTime(LocalDateTime.parse("2025-05-02T10:15:30"));
        List<AssetRequest> seen = new ArrayList<>();
        when(portfolioService.addImportedTradeV2(eq(USER), any(), any())).thenAnswer(call -> {
            seen.add(call.getArgument(1));
            return "Stock buy added to portfolio";
        });

        // When
        tradeCollisionRetry.addImportedTradeV2(USER, imported, null);

        // Then — a copy of its own, the time as the row wrote it
        assertNotSame(imported, seen.getFirst());
        assertEquals(LocalDateTime.parse("2025-05-02T10:15:30"), seen.getFirst().getOrderExecutionDateTime());
    }

    @Test
    void isCollision_whenNoCauseIsALockOrVersionConflict_isFalse() {
        // Given — a real constraint violation, not a lock or version conflict
        DataIntegrityViolationException notACollision = new DataIntegrityViolationException("duplicate key");

        // When / Then
        assertTrue(TradeCollisionRetry.isCollision(collision()));
        assertTrue(TradeCollisionRetry.isCollision(new CannotAcquireLockException("deadlock detected")));
        assertEquals(false, TradeCollisionRetry.isCollision(notACollision));
    }

    @Test
    void isCollision_whenConstraintViolationNamesTheHolderNameIndex_isTrue() {
        // Given — two first trades of a login both creating its own holder, the second refused by the name index its
        // ON CONFLICT does not name, as the pipeline saw it (W-511)
        DataIntegrityViolationException raced = new DataIntegrityViolationException("duplicate key",
                new ConstraintViolationException("duplicate key", new SQLException("23505"), "account_holder_name_idx"));

        // When / Then
        assertTrue(TradeCollisionRetry.isCollision(raced));
    }

    @Test
    void isCollision_whenConstraintViolationNamesThePnlYearIndex_isTrue() {
        // Given — two first trades of a year both inserting its P&L row, as Spring wraps it
        DataIntegrityViolationException raced = new DataIntegrityViolationException("duplicate key",
                new ConstraintViolationException("duplicate key", new SQLException("23505"), "pnl_user_year_idx"));

        // When / Then
        assertTrue(TradeCollisionRetry.isCollision(raced));
    }

    @Test
    void isCollision_whenConstraintViolationNamesAnotherConstraint_isFalse() {
        // Given — a duplicate no retry can cure
        DataIntegrityViolationException duplicate = new DataIntegrityViolationException("duplicate key",
                new ConstraintViolationException("duplicate key", new SQLException("23505"), "user_details_email_idx"));

        // When / Then
        assertEquals(false, TradeCollisionRetry.isCollision(duplicate));
    }

    @Test
    void addTransactionV2_whenTheTradeThrowsAnError_letsItThrough() {
        // Given -- not an exception a trade has, but a JVM error (W-282)
        StackOverflowError error = new StackOverflowError("deep");
        when(portfolioService.addTransactionV2(eq(USER), any(), anyList())).thenThrow(error);

        // When / Then -- the same error, one attempt
        assertSame(error, assertThrows(StackOverflowError.class, () -> tradeCollisionRetry.addTransactionV2(USER, request())));
        verify(portfolioService, times(1)).addTransactionV2(eq(USER), any(), anyList());
    }

    @Test
    void addTransactionV2_whenTheTradeThrowsACheckedException_wrapsIt() {
        // Given -- no trade path declares one, so reaching here is a defect (W-282)
        Exception checked = new IOException("unexpected");
        when(portfolioService.addTransactionV2(eq(USER), any(), anyList())).thenAnswer(call -> {
            throw checked;
        });

        // When
        IllegalStateException wrapped = assertThrows(IllegalStateException.class,
                () -> tradeCollisionRetry.addTransactionV2(USER, request()));

        // Then -- wrapped once, the cause kept
        assertSame(checked, wrapped.getCause());
        verify(portfolioService, times(1)).addTransactionV2(eq(USER), any(), anyList());
    }

    private static ObjectOptimisticLockingFailureException collision() {
        return new ObjectOptimisticLockingFailureException(ProfitAndLossEntity.class, "pnl-id");
    }

    private static AssetRequest request() {
        AssetRequest request = new AssetRequest();
        request.setStockCode("INFY");
        request.setQuantity(10.0);
        request.setPrice(100.0);
        return request;
    }
}
