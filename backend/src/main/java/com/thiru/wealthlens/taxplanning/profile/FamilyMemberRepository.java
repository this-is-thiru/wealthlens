package com.thiru.wealthlens.taxplanning.profile;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FamilyMemberRepository extends JpaRepository<FamilyMember, String> {

    /**
     * A profile's family in the order its members were added (W-501): a draft names a member by position in this list, so the
     * list the person is shown and the one the engine reads are this one, never the order rows happen to be stored in.
     */
    List<FamilyMember> findByProfileIdOrderByAuditMetadataCreatedAtAscIdAsc(String profileId);

    void deleteByProfileId(String profileId);
}
