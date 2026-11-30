package com.thiru.wealthlens.taxplanning.profile;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.taxengine.input.FamilySnapshot;
import com.thiru.wealthlens.taxengine.rules.condition.ResidentialStatus;
import java.time.LocalDate;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The profile's request records refuse each required fact on the way in, naming it in a sentence (W-395a): the one check of each field,
 * so a Jakarta constraint beside it would be a second.
 */
@Tag("unit")
class ProfileRequestRefusalsTest {

    private static final LocalDate BORN = LocalDate.of(1985, 6, 1);

    private static void assertRefused(ThrowingCallable call, String sentence) {
        assertThatThrownBy(call).isInstanceOf(BadRequestException.class).hasMessage(sentence);
    }

    @Test
    void applyTo_whenAProfileLacksAName_refusesNamingIt() {
        assertRefused(() -> new TaxpayerProfileRequest(" ", "ABCDE1234F", AssesseeKind.INDIVIDUAL, BORN, ResidentialStatus.RESIDENT,
                null, null, null).applyTo(new TaxpayerProfile()), "A name is required");
    }

    @Test
    void applyTo_whenAProfileLacksAKind_refusesNamingIt() {
        assertRefused(() -> new TaxpayerProfileRequest("Self", "ABCDE1234F", null, BORN, ResidentialStatus.RESIDENT, null, null, null)
                .applyTo(new TaxpayerProfile()), "A profile needs a kind");
    }

    @Test
    void applyTo_whenAProfileLacksAResidentialStatus_refusesNamingIt() {
        assertRefused(() -> new TaxpayerProfileRequest("Self", "ABCDE1234F", AssesseeKind.INDIVIDUAL, BORN, null, null, null, null)
                .applyTo(new TaxpayerProfile()), "A profile needs a residential status");
    }

    @Test
    void applyTo_whenAnIndividualLacksADateOfBirth_refusesNamingIt() {
        assertRefused(() -> new TaxpayerProfileRequest("Self", "ABCDE1234F", AssesseeKind.INDIVIDUAL, null, ResidentialStatus.RESIDENT,
                null, null, null).applyTo(new TaxpayerProfile()), "An individual needs a date of birth");
    }

    @Test
    void applyTo_whenAFamilyMemberLacksARelationship_refusesNamingIt() {
        assertRefused(() -> new FamilyMemberRequest("Asha", null, BORN, null, null, null, null, null, null).applyTo(new FamilyMember()),
                "A family member needs a relationship");
    }

    @Test
    void applyTo_whenAFamilyMemberLacksADateOfBirth_refusesNamingIt() {
        assertRefused(() -> new FamilyMemberRequest("Asha", FamilySnapshot.Relationship.SPOUSE, null, null, null, null, null, null, null)
                .applyTo(new FamilyMember()), "A family member needs a date of birth");
    }

    @Test
    void applyTo_whenAnEmployerLacksAType_refusesNamingIt() {
        assertRefused(() -> new EmployerRequest("Acme", "BLRA12345B", null, null, null).applyTo(new Employer()), "An employer needs a type");
    }

    @Test
    void applyTo_whenALenderLacksAKind_refusesNamingIt() {
        assertRefused(() -> new LenderRequest("A bank", null, null, null).applyTo(new Lender()), "A lender needs a kind");
    }

    @Test
    void applyTo_whenABankAccountLacksAKind_refusesNamingIt() {
        assertRefused(() -> new BankAccountRequest("A bank", null, null, null, null).applyTo(new BankAccount()), "A bank account needs a kind");
    }

    @Test
    void applyTo_whenALandlordLacksAName_refusesNamingIt() {
        assertRefused(() -> new LandlordRequest(null, null, null, null).applyTo(new Landlord()), "A name is required");
    }
}
