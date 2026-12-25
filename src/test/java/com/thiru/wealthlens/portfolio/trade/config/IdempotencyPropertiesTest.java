package com.thiru.wealthlens.portfolio.trade.config;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class IdempotencyPropertiesTest {

    @Test
    void constructor_whenTheWindowIsNotConfigured_refusesToStart() {
        // Given / When / Then -- an absent key binds as null; a window chosen in code would hide the missing setting
        assertThrows(IllegalStateException.class, () -> new IdempotencyProperties(null));
    }
}
