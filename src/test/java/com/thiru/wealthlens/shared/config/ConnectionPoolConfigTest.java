package com.thiru.wealthlens.shared.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.yaml.snakeyaml.Yaml;

/**
 * The shipped connection pool (W-449, D-1152): every environment holds three connections, set once in {@code application.yaml}.
 * Dev's database allows 20 connections, a few kept for its own workers; the default pool of ten left the deploy's checks no slot
 * when a second instance was connected (m1.14's dev run, 2026-12-01).
 */
class ConnectionPoolConfigTest {

    @SuppressWarnings("unchecked")
    private static Map<String, Object> at(Map<String, Object> tree, String... path) {
        Map<String, Object> node = tree;
        for (String key : path) {
            Object next = node == null ? null : node.get(key);
            node = next instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
        }
        return node;
    }

    private static Map<String, Object> shipped(String file) throws IOException {
        try (InputStream in = ConnectionPoolConfigTest.class.getResourceAsStream("/" + file)) {
            return new Yaml().load(in);
        }
    }

    @Test
    void applicationYaml_whenRead_holdsThreeConnections() throws IOException {
        // When
        Map<String, Object> hikari = at(shipped("application.yaml"), "spring", "datasource", "hikari");

        // Then
        assertThat(hikari).containsEntry("maximum-pool-size", 3);
    }

    @Test
    void applicationYaml_whenRead_setsThirtySecondSocketTimeout() throws IOException {
        // When
        Map<String, Object> driver = at(shipped("application.yaml"), "spring", "datasource", "hikari", "data-source-properties");

        // Then
        assertThat(driver).containsEntry("socketTimeout", 30);
    }

    @ParameterizedTest
    @ValueSource(strings = {"application-staging.yaml", "application-prod.yaml"})
    void profileYaml_whenRead_setsNoPoolOfItsOwn(String file) throws IOException {
        // When
        Map<String, Object> hikari = at(shipped(file), "spring", "datasource", "hikari");
        Map<String, Object> driver = at(hikari, "data-source-properties");

        // Then — the shipped settings hold for every environment
        assertThat(hikari == null ? Map.of() : hikari).doesNotContainKey("maximum-pool-size");
        assertThat(driver == null ? Map.of() : driver).doesNotContainKey("socketTimeout");
    }
}
