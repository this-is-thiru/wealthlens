package com.thiru.wealthlens.tax.planning.profile;

import com.thiru.wealthlens.shared.entity.model.CreatedWithId;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.planning.protection.ReadSubject;
import com.thiru.wealthlens.tax.planning.protection.TaxAccessLog;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The people and accounts a profile refers to, referenced by id across years ({@code DR 15} F3, F4). Each write first proves the
 * profile is this account's.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class TaxProfileReferenceService {

    /** The unique index on an employer's TAN within a profile ({@code V14__plain_personal_data.sql}). */
    private static final String EMPLOYER_TAN_INDEX = "tax_employers_tan_idx";

    private final TaxProfileService taxProfileService;
    private final FamilyMemberRepository familyMemberRepository;
    private final EmployerRepository employerRepository;
    private final LandlordRepository landlordRepository;
    private final LenderRepository lenderRepository;
    private final BankAccountRepository bankAccountRepository;
    private final TaxAccessLog taxAccessLog;

    public FamilyMember createFamilyMember(String email, String profileId, FamilyMemberRequest request) {
        return create(email, profileId, request, new FamilyMember(), familyMemberRepository);
    }

    public FamilyMember replaceFamilyMember(String email, String profileId, String id, FamilyMemberRequest request) {
        return replace(email, profileId, id, request, familyMemberRepository);
    }

    /** The profile's family, its read recorded: family composition and disability are special-category data ({@code DR 14} O1.1). */
    public List<FamilyMember> familyMembers(String email, String profileId) {
        taxProfileService.owned(email, profileId);
        taxAccessLog.record(email, ReadSubject.FAMILY_MEMBERS, profileId);
        return familyMemberRepository.findByProfileIdOrderByAuditMetadataCreatedAtAscIdAsc(profileId);
    }

    public Employer createEmployer(String email, String profileId, EmployerRequest request) {
        return create(email, profileId, request, new Employer(), employerRepository);
    }

    public Employer replaceEmployer(String email, String profileId, String id, EmployerRequest request) {
        return replace(email, profileId, id, request, employerRepository);
    }

    @Transactional(readOnly = true)
    public List<Employer> employers(String email, String profileId) {
        taxProfileService.owned(email, profileId);
        return employerRepository.findByProfileId(profileId);
    }

    public Landlord createLandlord(String email, String profileId, LandlordRequest request) {
        return create(email, profileId, request, new Landlord(), landlordRepository);
    }

    public Landlord replaceLandlord(String email, String profileId, String id, LandlordRequest request) {
        return replace(email, profileId, id, request, landlordRepository);
    }

    @Transactional(readOnly = true)
    public List<Landlord> landlords(String email, String profileId) {
        taxProfileService.owned(email, profileId);
        return landlordRepository.findByProfileId(profileId);
    }

    public Lender createLender(String email, String profileId, LenderRequest request) {
        return create(email, profileId, request, new Lender(), lenderRepository);
    }

    public Lender replaceLender(String email, String profileId, String id, LenderRequest request) {
        return replace(email, profileId, id, request, lenderRepository);
    }

    @Transactional(readOnly = true)
    public List<Lender> lenders(String email, String profileId) {
        taxProfileService.owned(email, profileId);
        return lenderRepository.findByProfileId(profileId);
    }

    /**
     * Refuses unless every id is one of this profile's landlords or lenders: a draft names only what its own profile holds
     * (W-239a C2a).
     *
     * @throws BadRequestException naming the first id the profile does not hold
     */
    @Transactional(readOnly = true)
    public void requireHeld(String profileId, Collection<String> landlordIds, Collection<String> lenderIds) {
        requireAmong(landlordIds, landlordRepository.findByProfileId(profileId).stream().map(Landlord::getId), "landlord",
                ProfileRefusal.Reason.LANDLORD_NOT_ON_FILE);
        requireAmong(lenderIds, lenderRepository.findByProfileId(profileId).stream().map(Lender::getId), "lender",
                ProfileRefusal.Reason.LENDER_NOT_ON_FILE);
    }

    private static void requireAmong(Collection<String> named, Stream<String> held, String kind,
            ProfileRefusal.Reason notHeld) {
        if (named.isEmpty()) {
            return;
        }
        Set<String> heldIds = held.collect(Collectors.toSet());
        named.stream().filter(id -> !heldIds.contains(id)).findFirst().ifPresent(id -> {
            throw ProfileRefusal.of(notHeld, kind + " " + id + " is not one of this profile's " + kind + "s");
        });
    }

    public BankAccount createBankAccount(String email, String profileId, BankAccountRequest request) {
        clearPreviousNomination(email, profileId, request);
        return create(email, profileId, request, new BankAccount(), bankAccountRepository);
    }

    public BankAccount replaceBankAccount(String email, String profileId, String id, BankAccountRequest request) {
        clearPreviousNomination(email, profileId, request);
        return replace(email, profileId, id, request, bankAccountRepository);
    }

    private void clearPreviousNomination(String email, String profileId, BankAccountRequest request) {
        if (Boolean.TRUE.equals(request.nominatedForRefund())) {
            taxProfileService.lockForRefundNomination(email, profileId);
            bankAccountRepository.findByProfileId(profileId).forEach(account -> account.setNominatedForRefund(false));
        }
    }

    @Transactional(readOnly = true)
    public List<BankAccount> bankAccounts(String email, String profileId) {
        taxProfileService.owned(email, profileId);
        return bankAccountRepository.findByProfileId(profileId);
    }

    private <T extends ProfileScoped & CreatedWithId> T create(String email, String profileId, ProfileReferenceRequest<T> request, T blank,
            JpaRepository<T, String> repository) {
        taxProfileService.owned(email, profileId);
        T record = request.applyTo(blank);
        record.setId(UUID.randomUUID().toString());
        record.setNewlyCreated(true);
        record.setProfileId(profileId);
        return save(record, repository);
    }

    private <T extends ProfileScoped & CreatedWithId> T replace(String email, String profileId, String id, ProfileReferenceRequest<T> request,
            JpaRepository<T, String> repository) {
        taxProfileService.owned(email, profileId);
        T stored = repository.findById(id)
                .filter(record -> profileId.equals(record.getProfileId()))
                .orElseThrow(() -> new BadRequestException("This profile holds no such record"));
        return save(request.applyTo(stored), repository);
    }

    /**
     * Saves and flushes, so the one unique index these records have — an employer's TAN within a profile, V14 — refuses here
     * rather than at commit. Only that refusal is the caller's; any other integrity failure is rethrown as the server's (W-395d).
     */
    private static <T> T save(T record, JpaRepository<T, String> repository) {
        try {
            return repository.saveAndFlush(record);
        } catch (DataIntegrityViolationException e) {
            if (record instanceof Employer && String.valueOf(e.getMostSpecificCause().getMessage()).contains(EMPLOYER_TAN_INDEX)) {
                throw ProfileRefusal.of(ProfileRefusal.Reason.EMPLOYER_ON_FILE, "This profile already holds an employer with that TAN");
            }
            throw e;
        }
    }
}
