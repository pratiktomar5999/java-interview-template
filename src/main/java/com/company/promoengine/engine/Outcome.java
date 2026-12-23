package com.company.promoengine.engine;

import java.math.BigDecimal;

sealed interface Outcome {

    record NotMet(String reason) implements Outcome {
    }

    record Grant(BigDecimal amount, String reason, Runnable effect) implements Outcome {
    }
}
