package com.thiru.wealthlens.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Properties;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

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
        long repeated = overrides.stringPropertyNames().stream()
                .filter(key -> overrides.getProperty(key).equals(base.getProperty(key)))
                .count();

        // Then
        assertThat(overrides).isNotEmpty();
        assertThat(repeated).as("keys in %s that repeat application.yaml's value", profile).isZero();
    }

    private static Properties read(String resource) {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource(resource));
        Properties properties = yaml.getObject();
        assertThat(properties).isNotNull();
        return properties;
    }
}
