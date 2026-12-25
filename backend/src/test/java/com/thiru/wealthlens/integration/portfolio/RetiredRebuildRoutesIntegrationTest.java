package com.thiru.wealthlens.integration.portfolio;

import com.thiru.wealthlens.integration.AbstractIntegrationTest;


import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The three rebuilds are gone (W-386b): each ran on staging and prod in W-348b (D-843, D-849) and nothing calls them since;
 * the trade-outcome one wrote rows unlike the live sale's. Each route answers 404 to a {@code SUPER_USER}, so none comes back
 * unnoticed.
 */
class RetiredRebuildRoutesIntegrationTest extends AbstractIntegrationTest {

    private static final String OPERATOR = "retired-rebuild-it@example.com";

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/v1/admin/portfolio/trade-outcomes/rebuild?dryRun=true",
            "/api/v1/admin/portfolio/users/someone@example.com/assets/rebuild?dryRun=true",
            "/api/v1/admin/portfolio/users/someone@example.com/profit-and-loss/rebuild?dryRun=true"})
    void rebuild_whenASuperUserPosts_answers404(String path) {
        // Given
        String token = generateToken(OPERATOR, "SUPER_USER");

        // When / Then
        client.post().uri(path).header("Authorization", "Bearer " + token).exchange().expectStatus().isEqualTo(404);
    }
}
