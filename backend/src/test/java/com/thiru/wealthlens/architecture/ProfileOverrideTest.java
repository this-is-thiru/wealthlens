package com.thiru.wealthlens.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Properties;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;

/**
 * A profile file holds only what it changes (W-441, D-1068). Spring reads it over application.yaml, so a key it repeats with the
 * same value is a second copy that a later edit of the base would leave behind.
 */
class ProfileOverrideTest {

    @ParameterizedTest
    @ValueSource(strings = {"application-staging.yaml", "application-prod.yaml"})
    void profileKeys_whenAProfileShips_eachDifferFromTheBase(String profile) {
        // Given
        Properties base = read("application.yaml");
        Properties overrides = read(profile);

        // When
        long repeated = repeats(base, overrides);

        // Then
        assertThat(overrides).isNotEmpty();
        assertThat(repeated).as("keys in %s that repeat application.yaml's value", profile).isZero();
    }

    /** YAML reads a boolean or a number as itself, not as a string, so every key is compared, whatever its value's type (W-498). */
    @ParameterizedTest
    @ValueSource(strings = {"true", "5"})
    void repeats_whenAProfileRepeatsABooleanOrANumber_countsIt(String value) {
        // Given — the base and the profile both say app.x: <value>
        Properties base = read(new ByteArrayResource(("app:\n  x: " + value + "\n").getBytes(StandardCharsets.UTF_8)));
        Properties overrides = read(new ByteArrayResource(("app:\n  x: " + value + "\n").getBytes(StandardCharsets.UTF_8)));

        // When
        long repeated = repeats(base, overrides);

        // Then
        assertThat(repeated).isEqualTo(1);
    }

    private static long repeats(Properties base, Properties overrides) {
        return overrides.keySet().stream().filter(key -> Objects.equals(overrides.get(key), base.get(key))).count();
    }

    private static Properties read(String resource) {
        return read(new ClassPathResource(resource));
    }

    private static Properties read(Resource resource) {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(resource);
        Properties properties = yaml.getObject();
        assertThat(properties).isNotNull();
        return properties;
    }
}
