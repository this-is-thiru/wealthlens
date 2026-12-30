package com.thiru.wealthlens.tax.planning.profile;

import com.thiru.wealthlens.shared.dto.EntryDate;
import com.thiru.wealthlens.shared.dto.NameLength;
import com.thiru.wealthlens.tax.engine.input.FamilySnapshot;
import com.thiru.wealthlens.tax.engine.rules.condition.DisabilitySeverity;
import java.time.LocalDate;

/**
 * What a client sends to create or replace a {@link FamilyMember}.
 *
 * @param pan left out or blank, the PAN on file stays (W-740)
 * @param removePan true to remove the PAN on file
 */
public record FamilyMemberRequest(@NameLength String name, FamilySnapshot.Relationship relationship, @EntryDate LocalDate dateOfBirth, Boolean dependant,
        DisabilitySeverity disability, @EntryDate LocalDate dateOfDeath, Boolean multipleBirthAfterFirstChild, Boolean residentInIndia,
        String pan, Boolean removePan) implements ProfileReferenceRequest<FamilyMember> {

    @Override
    public FamilyMember applyTo(FamilyMember record) {
        ProfileFacts.requireName(name);
        ProfileFacts.require(relationship, "relationship", "A family member needs a relationship");
        ProfileFacts.require(dateOfBirth, "dateOfBirth", "A family member needs a date of birth");
        record.setName(name);
        record.setRelationship(relationship);
        record.setDateOfBirth(dateOfBirth);
        record.setDependant(Boolean.TRUE.equals(dependant));
        record.setDisability(disability);
        record.setDateOfDeath(dateOfDeath);
        record.setMultipleBirthAfterFirstChild(Boolean.TRUE.equals(multipleBirthAfterFirstChild));
        record.setResidentInIndia(Boolean.TRUE.equals(residentInIndia));
        record.setPan(ProfileFacts.panToStore(pan, removePan, record.getPan()));
        return record;
    }
}
