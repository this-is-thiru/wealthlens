package com.thiru.wealthlens.tax.engine.input;

import static com.thiru.wealthlens.tax.engine.input.InputRefusals.refusal;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thiru.wealthlens.tax.engine.rules.money.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** What {@link HouseReinvestment} refuses, one bad field at a time; each message is the record's own (W-240b). */
class HouseReinvestmentTest {

    private static final LocalDate SOLD = LocalDate.of(2026, 5, 1);
    private static final LocalDate BOUGHT = LocalDate.of(2026, 9, 1);
    private static final Money COST = Money.of("9000000");

    @Test
    void construct_whenEveryFieldIsValid_isAccepted() {
        // When
        HouseReinvestment valid = new HouseReinvestment(SOLD, Optional.of(BOUGHT), false, COST, 0, 0, List.of());

        // Then
        assertThat(valid.newAssetCost()).isEqualTo(COST);
    }

    @Test
    void construct_whenOnlyADepositIsMade_isAcceptedWithoutAHouse() {
        // When — s.86(2): the house may come after the return (W-088i2)
        HouseReinvestment valid = new HouseReinvestment(SOLD, Optional.empty(), false, Money.ZERO, 0, 0,
                List.of(new HouseReinvestment.Deposit(BOUGHT, COST)));

        // Then
        assertThat(valid.newAssetOn()).isEmpty();
        assertThat(valid.deposits()).hasSize(1);
    }

    static Stream<Arguments> refusals() {
        String needs = "A reinvestment needs the original transfer's date and the new house's cost";
        String counts = "Counts of other houses may not be negative";
        return Stream.of(
                refusal("transferDate null", () -> new HouseReinvestment(null, Optional.of(BOUGHT), false, COST, 0, 0, List.of()),
                        needs),
                refusal("no house and no deposit", () -> new HouseReinvestment(SOLD, Optional.empty(), false, COST, 0, 0, List.of()),
                        "the new house's date, or a deposit"),
                refusal("deposit date null", () -> new HouseReinvestment.Deposit(null, COST), "A deposit for a new house needs"),
                refusal("deposit amount null", () -> new HouseReinvestment.Deposit(BOUGHT, null),
                        "A deposit for a new house needs"),
                refusal("deposit amount nil", () -> new HouseReinvestment.Deposit(BOUGHT, Money.ZERO),
                        "A deposit for a new house needs"),
                refusal("newAssetCost null", () -> new HouseReinvestment(SOLD, Optional.of(BOUGHT), false, null, 0, 0, List.of()),
                        needs),
                refusal("newAssetCost negative", () -> new HouseReinvestment(SOLD, Optional.of(BOUGHT), false, Money.of("-1"), 0, 0, List.of()),
                        "The new house's cost may not be negative"),
                refusal("otherHousesOwned negative", () -> new HouseReinvestment(SOLD, Optional.of(BOUGHT), false, COST, -1, 0, List.of()),
                        counts),
                refusal("otherHousesAcquired negative", () -> new HouseReinvestment(SOLD, Optional.of(BOUGHT), false, COST, 0, -1, List.of()),
                        counts));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refusals")
    void construct_whenOneFieldIsBad_isRefusedNamingIt(String badField, ThrowingCallable construct, String message) {
        // When / Then
        assertThatThrownBy(construct).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(message);
    }
}
