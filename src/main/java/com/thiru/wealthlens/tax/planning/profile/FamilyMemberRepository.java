package com.thiru.wealthlens.tax.planning.profile;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FamilyMemberRepository extends JpaRepository<FamilyMember, String> {

    /**
     * A profile's family in the order its members were added (W-501): the list the person is shown and the one the engine reads,
     * never the order rows happen to be stored in. A draft names a member by id (W-503); one stored before named them by position
     * in this list, which is how it is read.
     */
    List<FamilyMember> findByProfileIdOrderByAuditMetadataCreatedAtAscIdAsc(String profileId);

    void deleteByProfileId(String profileId);
}
