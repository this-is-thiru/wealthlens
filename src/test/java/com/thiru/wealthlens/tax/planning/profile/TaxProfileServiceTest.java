package com.thiru.wealthlens.tax.planning.profile;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderMoved;
import com.thiru.wealthlens.portfolio.holding.dto.AccountHolderRefusal;
import com.thiru.wealthlens.portfolio.holding.dto.enums.AccountHolderRefusalReason;
import com.thiru.wealthlens.portfolio.holding.service.AccountHolders;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.tax.engine.rules.condition.ResidentialStatus;
import com.thiru.wealthlens.tax.planning.protection.TaxAccessLog;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * A profile save is refused as a duplicate only where a unique index says which (W-481): the PAN ({@code tax_profiles_pan_idx},
 * V14) or the account holder ({@code tax_profiles_account_holder_idx}, V43). Any other integrity failure is the server's.
 */
@ExtendWith(MockitoExtension.class)
class TaxProfileServiceTest {

    private static final String EMAIL = "user@example.com";

    @Mock
    private TaxpayerProfileRepository taxpayerProfileRepository;
    @Mock
    private AccountHolders accountHolders;
    @Mock
    private TaxAccessLog taxAccessLog;
    @InjectMocks
    private TaxProfileService service;

    private static DataIntegrityViolationException refusedBy(String reason) {
        return new DataIntegrityViolationException("could not execute statement", new SQLException(reason));
    }

    private static TaxpayerProfileRequest request(String accountHolderId) {
        return new TaxpayerProfileRequest("Ravi", "ABCDE1234F", AssesseeKind.INDIVIDUAL, LocalDate.of(1985, 6, 1),
                ResidentialStatus.RESIDENT, null, null, accountHolderId);
    }

    @Test
    void create_whenTheDatabaseRefusesTheHolder_answersHolderTaken() {
        // Given
        when(taxpayerProfileRepository.saveAndFlush(any())).thenThrow(refusedBy(
                "ERROR: duplicate key value violates unique constraint \"tax_profiles_account_holder_idx\""));

        // When / Then
        assertThatThrownBy(() -> service.create(EMAIL, request("h1")))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Another profile of this account already names this account holder")
                .extracting(refused -> ((ExplainedRefusalException) refused).getFacts())
                .isEqualTo(new ProfileRefusal(ProfileRefusal.Reason.HOLDER_TAKEN, Optional.empty()));
    }

    @Test
    void create_whenTheDatabaseRefusesThePan_answersTheMaskedPan() {
        // Given
        when(taxpayerProfileRepository.saveAndFlush(any())).thenThrow(refusedBy(
                "ERROR: duplicate key value violates unique constraint \"tax_profiles_pan_idx\""));

        // When / Then: ABCDE1234F masked is its first three letters, five X, then from the ninth character
        assertThatThrownBy(() -> service.create(EMAIL, request(null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("A profile already holds the PAN ABCXXXXX4F")
                .extracting(refused -> ((ExplainedRefusalException) refused).getFacts())
                .isEqualTo(new ProfileRefusal(ProfileRefusal.Reason.PAN_ON_FILE, Optional.empty()));
    }

    @Test
    void create_whenTheDatabaseRefusesAnythingElse_rethrowsIt() {
        // Given
        DataIntegrityViolationException refusal = refusedBy("ERROR: null value in column \"email\" violates not-null constraint");
        when(taxpayerProfileRepository.saveAndFlush(any())).thenThrow(refusal);

        // When / Then
        assertThatThrownBy(() -> service.create(EMAIL, request(null))).isSameAs(refusal);
    }

    @Test
    void moveHolder_whenBothPeopleHaveAProfile_refusesWithTheReasonAsACode() {
        // Given
        when(taxpayerProfileRepository.findByEmailAndAccountHolderId(EMAIL, "ravi-id")).thenReturn(List.of(new TaxpayerProfile()));
        when(taxpayerProfileRepository.findByEmailAndAccountHolderId(EMAIL, "own-id")).thenReturn(List.of(new TaxpayerProfile()));

        // When / Then
        assertThatThrownBy(() -> service.moveHolder(new AccountHolderMoved(EMAIL, "ravi-id", "own-id"))).extracting("facts")
                .isEqualTo(new AccountHolderRefusal(AccountHolderRefusalReason.BOTH_HAVE_TAX_PROFILE));
    }
}
