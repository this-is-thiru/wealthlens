package com.thiru.wealthlens.tax.engine.input;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** What a futures and options result, and a carried business loss, refuse to hold (W-622a). */
class DerivativeResultTest {

    @Test
    void create_whenTheBrokerIsMissing_isRefused() {
        // When / Then
        assertThatThrownBy(() -> new DerivativeResult(" ", Money.of("100"), Map.of())).hasMessageContaining("needs the broker");
    }

    @Test
    void create_whenAnAmountIsMissing_isRefusedNamingTheBroker() {
        // When / Then
        assertThatThrownBy(() -> new DerivativeResult("ZERODHA", null, Map.of())).hasMessageContaining("result from ZERODHA");
        assertThatThrownBy(() -> new DerivativeResult("ZERODHA", Money.ZERO, null)).hasMessageContaining("result from ZERODHA");
    }

    @Test
    void create_whenAChargeIsNegativeOrHasNoCode_isRefused() {
        // When / Then
        assertThatThrownBy(() -> new DerivativeResult("FYERS", Money.ZERO, Map.of("STT", Money.of("-1"))))
                .hasMessageContaining("'STT'");
        assertThatThrownBy(() -> new DerivativeResult("FYERS", Money.ZERO, Map.of(" ", Money.of("1"))))
                .hasMessageContaining("needs its code");
    }

    @Test
    void createCarriedLoss_whenMoreWasSetOffThanWasLost_isRefused() {
        // When / Then
        assertThatThrownBy(() -> new CarriedBusinessLoss(Money.of("100"), Money.of("101"), true))
                .hasMessageContaining("A carried business loss");
    }
}
