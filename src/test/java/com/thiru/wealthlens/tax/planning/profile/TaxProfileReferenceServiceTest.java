package com.thiru.wealthlens.tax.planning.profile;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.shared.exception.ExplainedRefusalException;
import com.thiru.wealthlens.tax.planning.enums.EmployerType;
import com.thiru.wealthlens.tax.planning.protection.TaxAccessLog;
import java.sql.SQLException;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * A profile's records are refused as a duplicate only where a unique index says so (W-395d): an employer's TAN
 * ({@code tax_employers_tan_idx}, V14). Any other integrity failure, of any kind of record, is the server's, not the caller's.
 */
@ExtendWith(MockitoExtension.class)
class TaxProfileReferenceServiceTest {

    @Mock
    private TaxProfileService taxProfileService;
    @Mock
    private FamilyMemberRepository familyMemberRepository;
    @Mock
    private EmployerRepository employerRepository;
    @Mock
    private LandlordRepository landlordRepository;
    @Mock
    private LenderRepository lenderRepository;
    @Mock
    private BankAccountRepository bankAccountRepository;
    @Mock
    private TaxAccessLog taxAccessLog;
    @InjectMocks
    private TaxProfileReferenceService service;

    private static DataIntegrityViolationException refusedBy(String reason) {
        return new DataIntegrityViolationException("could not execute statement", new SQLException(reason));
    }

    @Test
    void createEmployer_whenTheTanIndexRefusesIt_expected400NamingTheTan() {
        // Given
        when(employerRepository.saveAndFlush(any())).thenThrow(refusedBy(
                "ERROR: duplicate key value violates unique constraint \"tax_employers_tan_idx\""));

        // When / Then
        assertThatThrownBy(() -> service.createEmployer("user@example.com", "p1",
                new EmployerRequest("Acme", "BLRA12345B", null, EmployerType.PRIVATE, null, null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("This profile already holds an employer with that TAN")
                .extracting(refused -> ((ExplainedRefusalException) refused).getFacts())
                .isEqualTo(new ProfileRefusal(ProfileRefusal.Reason.EMPLOYER_ON_FILE, Optional.empty()));
    }

    @Test
    void createEmployer_whenAnotherConstraintRefusesIt_isNotCalledADuplicate() {
        // Given
        when(employerRepository.saveAndFlush(any())).thenThrow(refusedBy(
                "ERROR: null value in column \"profile_id\" violates not-null constraint"));

        // When / Then
        assertThatThrownBy(() -> service.createEmployer("user@example.com", "p1",
                new EmployerRequest("Acme", "BLRA12345B", null, EmployerType.PRIVATE, null, null)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void createLandlord_whenAConstraintRefusesIt_isNotCalledAnEmployersTan() {
        // Given
        when(landlordRepository.saveAndFlush(any())).thenThrow(refusedBy(
                "ERROR: null value in column \"profile_id\" violates not-null constraint"));

        // When / Then
        assertThatThrownBy(() -> service.createLandlord("user@example.com", "p1", new LandlordRequest("Ravi", null, null, null, null)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
