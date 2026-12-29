package com.thiru.wealthlens.integration.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.thiru.wealthlens.identity.auth.entity.UserDetail;
import com.thiru.wealthlens.identity.privacy.AccountErasureRequest;
import com.thiru.wealthlens.identity.privacy.AccountErasureRequestRepository;
import com.thiru.wealthlens.integration.AbstractIntegrationTest;
import java.net.URI;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** An admin finds a person by part of their email (W-877). */
class AccountSearchIntegrationTest extends AbstractIntegrationTest {

    private static final String ROUTE = "/api/v1/admin/auth/accounts";
    private static final LocalDateTime SIGNED_IN = LocalDateTime.parse("2026-12-01T08:00:00");

    @Autowired
    private AccountErasureRequestRepository accountErasureRequestRepository;

    @BeforeEach
    void threePeople() {
        account("meera.shah@example.com");
        account("ravi@example.org");
        account("meena@example.com");
    }

    @Test
    void accounts_whenPartOfAnEmailIsSearched_findsThoseHoldingItWhateverItsCase() {
        // When
        JsonNode page = search("?search=MEE");

        // Then
        assertThat(page.get("content").findValuesAsString("email")).containsExactly("meena@example.com", "meera.shah@example.com");
        assertThat(page.get("content").findValuesAsString("lastSignedInAt")).containsOnly("2026-12-01T08:00:00Z");
        assertThat(page.get("content").get(0).propertyNames()).containsExactlyInAnyOrder("email", "lastSignedInAt", "waitingForErasure");
    }

    @Test
    void accounts_whenNobodyHoldsTheText_isEmpty() {
        // When / Then — a percent sign is a letter like another, not "anything"
        assertThat(search("?search=nobody").get("page").get("totalElements").asInt()).isZero();
        assertThat(search("?search=%25").get("page").get("totalElements").asInt()).isZero();
    }

    @Test
    void accounts_whenNothingIsSearchedFor_listsEveryoneAPageAtATime() {
        // When
        JsonNode second = search("?size=1&page=1");

        // Then
        assertThat(second.get("page").get("totalElements").asInt()).isEqualTo(3);
        assertThat(second.get("content").findValuesAsString("email")).containsExactly("meera.shah@example.com");
    }

    @Test
    void accounts_whenAnErasureWaits_saysSoOfThatPersonAlone() {
        // Given — Ravi's was done and Ravi registered again since, so nothing of Ravi's waits
        erasure("meera.shah@example.com", null);
        erasure("ravi@example.org", SIGNED_IN.minusDays(9));

        // When
        JsonNode people = search("").get("content");

        // Then
        assertThat(people.findValuesAsString("email")).containsExactly("meena@example.com", "meera.shah@example.com", "ravi@example.org");
        assertThat(people.findValues("waitingForErasure").stream().map(JsonNode::asBoolean)).containsExactly(false, true, false);
    }

    @Test
    void accounts_whenTheCallerIsNotAnAdmin_isForbidden() {
        // When / Then
        client.get().uri(ROUTE).header("Authorization", "Bearer " + generateToken("ravi@example.org")).exchange().expectStatus().isEqualTo(403);
    }

    private JsonNode search(String query) {
        byte[] answer = client.get().uri(URI.create(serverUrl + ROUTE + query))
                .header("Authorization", "Bearer " + generateToken("search-admin@example.com", "SUPER_USER"))
                .exchange().expectStatus().isEqualTo(200).expectBody().returnResult().getResponseBody();
        return JsonMapper.builder().build().readTree(answer);
    }

    private void account(String email) {
        UserDetail user = new UserDetail();
        user.setEmail(email);
        user.setPassword("no test signs in with this");
        user.setRoles("USER");
        user.setLastSignedInAt(SIGNED_IN);
        saveLogin(user);
    }

    private void erasure(String email, LocalDateTime erasedAt) {
        AccountErasureRequest request = new AccountErasureRequest();
        request.setEmail(email);
        request.setRequestedAt(SIGNED_IN.minusDays(10));
        request.setErasedAt(erasedAt);
        accountErasureRequestRepository.save(request);
    }
}
