package com.thiru.wealthlens.tax.planning.jobs;

import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.planning.profile.BankAccount;
import com.thiru.wealthlens.tax.planning.profile.BankAccountRepository;
import com.thiru.wealthlens.tax.planning.profile.Employer;
import com.thiru.wealthlens.tax.planning.profile.EmployerRepository;
import com.thiru.wealthlens.tax.planning.profile.FamilyMember;
import com.thiru.wealthlens.tax.planning.profile.FamilyMemberRepository;
import com.thiru.wealthlens.tax.planning.profile.Landlord;
import com.thiru.wealthlens.tax.planning.profile.LandlordRepository;
import com.thiru.wealthlens.tax.planning.profile.Lender;
import com.thiru.wealthlens.tax.planning.profile.LenderRepository;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileService;
import com.thiru.wealthlens.tax.planning.workspace.DraftReferences;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deletes one person or account a profile refers to, at its owner's asking (W-748). One a draft still names is refused, so no draft
 * is left naming a record that is gone; {@link ThirdPartyRetention} deletes landlords and lenders on policy.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class ProfileReferenceRemoval {

    private final TaxProfileService taxProfileService;
    private final DraftReferences draftReferences;
    private final FamilyMemberRepository familyMembers;
    private final EmployerRepository employers;
    private final LandlordRepository landlords;
    private final LenderRepository lenders;
    private final BankAccountRepository bankAccounts;
    private final JobFailureRepository jobFailures;

    public void removeFamilyMember(String email, String profileId, String id) {
        FamilyMember held = held(email, profileId, id, familyMembers, FamilyMember::getProfileId);
        draftReferences.requireNoneNamesFamilyMember(profileId, id);
        familyMembers.delete(held);
    }

    public void removeEmployer(String email, String profileId, String id) {
        Employer held = held(email, profileId, id, employers, Employer::getProfileId);
        employers.delete(held);
    }

    public void removeLandlord(String email, String profileId, String id) {
        Landlord held = held(email, profileId, id, landlords, Landlord::getProfileId);
        draftReferences.requireNoneNamesLandlord(profileId, id);
        landlords.delete(held);
        jobFailures.deleteBySubject(JobFailure.forLandlord(id));
    }

    public void removeLender(String email, String profileId, String id) {
        Lender held = held(email, profileId, id, lenders, Lender::getProfileId);
        draftReferences.requireNoneNamesLender(profileId, id);
        lenders.delete(held);
        jobFailures.deleteBySubject(JobFailure.forLender(id));
    }

    public void removeBankAccount(String email, String profileId, String id) {
        BankAccount held = held(email, profileId, id, bankAccounts, BankAccount::getProfileId);
        bankAccounts.delete(held);
    }

    private <T> T held(String email, String profileId, String id, JpaRepository<T, String> records, Function<T, String> profileOf) {
        taxProfileService.owned(email, profileId);
        return records.findById(id).filter(record -> profileId.equals(profileOf.apply(record)))
                .orElseThrow(() -> new BadRequestException("This profile holds no such record"));
    }
}
