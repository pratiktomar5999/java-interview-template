package com.company.promoengine.engine;

import com.company.promoengine.domain.Money;
import java.math.BigDecimal;

final class UnitRun {

    private int count;
    private BigDecimal unitPrice;
    private boolean bundled;

    UnitRun(int count, BigDecimal unitPrice, boolean bundled) {
        this.count = count;
        this.unitPrice = unitPrice;
        this.bundled = bundled;
    }

    int count() {
        return count;
    }

    BigDecimal unitPrice() {
        return unitPrice;
    }

    boolean bundled() {
        return bundled;
    }

    BigDecimal price() {
        return Money.extended(unitPrice, count);
    }

    void reduceUnitPrice(BigDecimal amount) {
        unitPrice = unitPrice.subtract(amount);
    }

    void markBundled() {
        bundled = true;
    }

    UnitRun splitAfter(int size) {
        var rest = new UnitRun(count - size, unitPrice, bundled);
        count = size;
        return rest;
    }
}
