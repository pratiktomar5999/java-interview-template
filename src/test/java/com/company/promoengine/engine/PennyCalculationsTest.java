package com.company.promoengine.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class PennyCalculationsTest {

    @Test
    void equalWeightsGiveTheExtraCentToTheEarliestLine() {
        assertThat(allocate("10.00", "50.00", "50.00", "50.00"))
                .containsExactlyElementsOf(money("3.34", "3.33", "3.33"));
    }

    @Test
    void largestRemainderWinsOverRequestOrder() {
        assertThat(allocate("0.01", "1.00", "3.00")).containsExactlyElementsOf(money("0.00", "0.01"));
    }

    @Test
    void zeroWeightLinesReceiveNothing() {
        assertThat(allocate("0.01", "0.00", "5.00", "5.00"))
                .containsExactlyElementsOf(money("0.00", "0.01", "0.00"));
    }

    @Test
    void fullGrantReturnsTheWeights() {
        assertThat(allocate("0.03", "0.01", "0.02")).containsExactlyElementsOf(money("0.01", "0.02"));
    }

    @Test
    void zeroTotalWithZeroWeightsIsSafe() {
        assertThat(allocate("0.00", "0.00", "0.00")).containsExactlyElementsOf(money("0.00", "0.00"));
    }

    @Test
    void rejectsMoreThanTheWeightsCanAbsorb() {
        assertThatThrownBy(() -> allocate("1.01", "1.00")).isInstanceOf(IllegalArgumentException.class);
    }

    private static List<BigDecimal> allocate(String total, String... weights) {
        return PennyCalculations.allocate(new BigDecimal(total), money(weights));
    }

    private static List<BigDecimal> money(String... amounts) {
        return Arrays.stream(amounts).map(BigDecimal::new).toList();
    }
}
