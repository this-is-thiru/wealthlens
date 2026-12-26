package com.thiru.wealthlens.tax.planning.profile.controller;

import com.thiru.wealthlens.shared.web.CallerEmail;
import com.thiru.wealthlens.shared.web.MeApi;
import com.thiru.wealthlens.tax.planning.jobs.ProfileReferenceRemoval;
import com.thiru.wealthlens.tax.planning.profile.BankAccountRequest;
import com.thiru.wealthlens.tax.planning.profile.BankAccountResponse;
import com.thiru.wealthlens.tax.planning.profile.EmployerRequest;
import com.thiru.wealthlens.tax.planning.profile.EmployerResponse;
import com.thiru.wealthlens.tax.planning.profile.FamilyMemberRequest;
import com.thiru.wealthlens.tax.planning.profile.FamilyMemberResponse;
import com.thiru.wealthlens.tax.planning.profile.LandlordRequest;
import com.thiru.wealthlens.tax.planning.profile.LandlordResponse;
import com.thiru.wealthlens.tax.planning.profile.LenderRequest;
import com.thiru.wealthlens.tax.planning.profile.LenderResponse;
import com.thiru.wealthlens.tax.planning.profile.TaxProfileReferenceService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The people and accounts a profile refers to. A {@code /me} route: the caller is the token's, and the service refuses a profile that is not theirs ({@code DR 14} O2). */
@RequiredArgsConstructor
@MeApi
@RequestMapping("/profiles/{profileId}")
@RestController
public class TaxProfileReferenceController {

    private final TaxProfileReferenceService service;
    private final ProfileReferenceRemoval profileReferenceRemoval;

    @PostMapping("/family-members")
    public FamilyMemberResponse createFamilyMember(@CallerEmail String email, @PathVariable String profileId, @Valid @RequestBody FamilyMemberRequest request) {
        return FamilyMemberResponse.of(service.createFamilyMember(email, profileId, request));
    }

    @GetMapping("/family-members")
    public List<FamilyMemberResponse> familyMembers(@CallerEmail String email, @PathVariable String profileId) {
        return service.familyMembers(email, profileId).stream().map(FamilyMemberResponse::of).toList();
    }

    @PutMapping("/family-members/{id}")
    public FamilyMemberResponse replaceFamilyMember(@CallerEmail String email, @PathVariable String profileId, @PathVariable String id,
            @Valid @RequestBody FamilyMemberRequest request) {
        return FamilyMemberResponse.of(service.replaceFamilyMember(email, profileId, id, request));
    }

    @PostMapping("/employers")
    public EmployerResponse createEmployer(@CallerEmail String email, @PathVariable String profileId, @Valid @RequestBody EmployerRequest request) {
        return EmployerResponse.of(service.createEmployer(email, profileId, request));
    }

    @GetMapping("/employers")
    public List<EmployerResponse> employers(@CallerEmail String email, @PathVariable String profileId) {
        return service.employers(email, profileId).stream().map(EmployerResponse::of).toList();
    }

    @PutMapping("/employers/{id}")
    public EmployerResponse replaceEmployer(@CallerEmail String email, @PathVariable String profileId, @PathVariable String id,
            @Valid @RequestBody EmployerRequest request) {
        return EmployerResponse.of(service.replaceEmployer(email, profileId, id, request));
    }

    @PostMapping("/landlords")
    public LandlordResponse createLandlord(@CallerEmail String email, @PathVariable String profileId, @Valid @RequestBody LandlordRequest request) {
        return LandlordResponse.of(service.createLandlord(email, profileId, request));
    }

    @GetMapping("/landlords")
    public List<LandlordResponse> landlords(@CallerEmail String email, @PathVariable String profileId) {
        return service.landlords(email, profileId).stream().map(LandlordResponse::of).toList();
    }

    @PutMapping("/landlords/{id}")
    public LandlordResponse replaceLandlord(@CallerEmail String email, @PathVariable String profileId, @PathVariable String id,
            @Valid @RequestBody LandlordRequest request) {
        return LandlordResponse.of(service.replaceLandlord(email, profileId, id, request));
    }

    @PostMapping("/lenders")
    public LenderResponse createLender(@CallerEmail String email, @PathVariable String profileId, @Valid @RequestBody LenderRequest request) {
        return LenderResponse.of(service.createLender(email, profileId, request));
    }

    @GetMapping("/lenders")
    public List<LenderResponse> lenders(@CallerEmail String email, @PathVariable String profileId) {
        return service.lenders(email, profileId).stream().map(LenderResponse::of).toList();
    }

    @PutMapping("/lenders/{id}")
    public LenderResponse replaceLender(@CallerEmail String email, @PathVariable String profileId, @PathVariable String id,
            @Valid @RequestBody LenderRequest request) {
        return LenderResponse.of(service.replaceLender(email, profileId, id, request));
    }

    @PostMapping("/bank-accounts")
    public BankAccountResponse createBankAccount(@CallerEmail String email, @PathVariable String profileId, @Valid @RequestBody BankAccountRequest request) {
        return BankAccountResponse.of(service.createBankAccount(email, profileId, request));
    }

    @GetMapping("/bank-accounts")
    public List<BankAccountResponse> bankAccounts(@CallerEmail String email, @PathVariable String profileId) {
        return service.bankAccounts(email, profileId).stream().map(BankAccountResponse::of).toList();
    }

    @PutMapping("/bank-accounts/{id}")
    public BankAccountResponse replaceBankAccount(@CallerEmail String email, @PathVariable String profileId, @PathVariable String id,
            @Valid @RequestBody BankAccountRequest request) {
        return BankAccountResponse.of(service.replaceBankAccount(email, profileId, id, request));
    }

    @DeleteMapping("/family-members/{id}")
    public void deleteFamilyMember(@CallerEmail String email, @PathVariable String profileId, @PathVariable String id) {
        profileReferenceRemoval.removeFamilyMember(email, profileId, id);
    }

    @DeleteMapping("/employers/{id}")
    public void deleteEmployer(@CallerEmail String email, @PathVariable String profileId, @PathVariable String id) {
        profileReferenceRemoval.removeEmployer(email, profileId, id);
    }

    @DeleteMapping("/landlords/{id}")
    public void deleteLandlord(@CallerEmail String email, @PathVariable String profileId, @PathVariable String id) {
        profileReferenceRemoval.removeLandlord(email, profileId, id);
    }

    @DeleteMapping("/lenders/{id}")
    public void deleteLender(@CallerEmail String email, @PathVariable String profileId, @PathVariable String id) {
        profileReferenceRemoval.removeLender(email, profileId, id);
    }

    @DeleteMapping("/bank-accounts/{id}")
    public void deleteBankAccount(@CallerEmail String email, @PathVariable String profileId, @PathVariable String id) {
        profileReferenceRemoval.removeBankAccount(email, profileId, id);
    }
}
