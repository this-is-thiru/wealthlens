package com.thiru.wealthlens.tax.planning.profile;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.thiru.wealthlens.shared.dto.EntryDate;
import com.thiru.wealthlens.shared.dto.NameLength;
import com.thiru.wealthlens.shared.exception.BadRequestException;
import com.thiru.wealthlens.tax.engine.rules.condition.DisabilitySeverity;
import com.thiru.wealthlens.tax.engine.rules.condition.ResidentialStatus;
import java.time.LocalDate;

/**
 * What a client sends to create or replace a {@link TaxpayerProfile}.
 *
 * @param pan left out or blank, the PAN on file stays: it is only ever shown masked, so a form cannot send it back (W-760)
 */
public record TaxpayerProfileRequest(@NameLength String name, String pan, AssesseeKind kind, @EntryDate LocalDate dateOfBirth,
        ResidentialStatus residentialStatus, DisabilitySeverity disability, @EntryDate LocalDate dateOfDeath,
        String accountHolderId) {

    /** A body saying it holds the portfolio is refused rather than read: the holder it names is whose trades it is taxed on (W-505b C1a). */
    @JsonSetter("holdsPortfolio")
    void refuseHoldsPortfolio(Boolean holds) {
        throw new BadRequestException("A profile names the holder whose trades are its own by accountHolderId;"
                + " GET /api/v1/me/portfolio/account-holders lists them");
    }

    TaxpayerProfile applyTo(TaxpayerProfile profile) {
        ProfileFacts.requireName(name);
        String panToStore = ProfileFacts.panToStore(pan, false, profile.getPan());
        new Pan(panToStore);
        ProfileFacts.require(kind, "kind", "A profile needs a kind");
        ProfileFacts.require(residentialStatus, "residentialStatus", "A profile needs a residential status");
        if (kind == AssesseeKind.INDIVIDUAL) {
            ProfileFacts.require(dateOfBirth, "dateOfBirth", "An individual needs a date of birth");
        }
        profile.setName(name);
        profile.setPan(panToStore);
        profile.setKind(kind);
        profile.setDateOfBirth(dateOfBirth);
        profile.setResidentialStatus(residentialStatus);
        profile.setDisability(disability);
        profile.setDateOfDeath(dateOfDeath);
        if (accountHolderId != null && accountHolderId.isBlank()) {
            throw new BadRequestException("An account holder, where given, is one of GET /api/v1/me/portfolio/account-holders, by id");
        }
        profile.setAccountHolderId(accountHolderId == null ? null : accountHolderId.strip());
        return profile;
    }
}
