package com.thiru.wealthlens.identity.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Controls new accounts only. A missing open value binds to false so registration stays closed unless explicitly enabled. */
@ConfigurationProperties(prefix = "app.auth.registration")
public record RegistrationAccess(boolean open) {}
