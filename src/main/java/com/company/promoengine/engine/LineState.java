package com.company.promoengine.engine;

import com.company.promoengine.domain.CartItem;
import com.company.promoengine.domain.Money;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class LineState {

    private final CartItem item;
    private final List<UnitRun> runs = new ArrayList<>();
    private boolean itemDiscounted;

    LineState(CartItem item) {
        this.item = item;
        runs.add(new UnitRun(item.quantity(), Money.of(item.unitPrice()), false));
    }

    CartItem item() {
        return item;
    }

    boolean itemDiscounted() {
        return itemDiscounted;
    }

    BigDecimal currentPrice() {
        return priceOf(runs);
    }

    List<UnitRun> unbundledRuns() {
        return runs.stream().filter(run -> !run.bundled()).toList();
    }

    int unbundledCount() {
        return unbundledRuns().stream().mapToInt(UnitRun::count).sum();
    }

    BigDecimal unbundledPrice() {
        return priceOf(unbundledRuns());
    }

    BigDecimal priceOfFirstUnbundled(int units) {
        BigDecimal price = Money.ZERO;
        int remaining = units;
        for (UnitRun run : unbundledRuns()) {
            int taken = Math.min(remaining, run.count());
            price = price.add(Money.extended(run.unitPrice(), taken));
            remaining -= taken;
        }
        return price;
    }

    void discountUnbundled(BigDecimal amount) {
        spread(unbundledRuns(), amount);
        markItemDiscounted(amount);
    }

    void discountAll(BigDecimal amount) {
        spread(List.copyOf(runs), amount);
    }

    void free(UnitRun run, int units) {
        splitIfLarger(run, units);
        markItemDiscounted(run.price());
        run.reduceUnitPrice(run.unitPrice());
    }

    void bundle(int units, BigDecimal savings) {
        var consumed = new ArrayList<UnitRun>();
        int remaining = units;
        for (UnitRun run : unbundledRuns()) {
            if (remaining == 0) {
                break;
            }
            splitIfLarger(run, remaining);
            run.markBundled();
            consumed.add(run);
            remaining -= run.count();
        }
        spread(consumed, savings);
        markItemDiscounted(savings);
    }

    private void markItemDiscounted(BigDecimal amount) {
        itemDiscounted |= amount.signum() > 0;
    }

    private void spread(List<UnitRun> targets, BigDecimal amount) {
        if (amount.signum() == 0) {
            return;
        }
        BigInteger amountCents = PennyCalculations.toCents(amount);
        BigInteger baseCents = PennyCalculations.toCents(priceOf(targets));
        if (amountCents.compareTo(baseCents) > 0) {
            throw new IllegalArgumentException("Discount " + amount + " exceeds the price of its units");
        }

        record Share(UnitRun run, BigInteger remainder) {
        }
        var shares = new ArrayList<Share>();
        BigInteger leftover = amountCents;
        for (UnitRun run : targets) {
            BigInteger[] division = amountCents
                    .multiply(PennyCalculations.toCents(run.unitPrice()))
                    .divideAndRemainder(baseCents);
            run.reduceUnitPrice(PennyCalculations.toMoney(division[0]));
            leftover = leftover.subtract(division[0].multiply(BigInteger.valueOf(run.count())));
            shares.add(new Share(run, division[1]));
        }

        shares.sort(Comparator.comparing(Share::remainder).reversed());
        for (Share share : shares) {
            if (leftover.signum() == 0) {
                break;
            }
            int units = leftover.min(BigInteger.valueOf(share.run().count())).intValueExact();
            splitIfLarger(share.run(), units);
            share.run().reduceUnitPrice(PennyCalculations.toMoney(BigInteger.ONE));
            leftover = leftover.subtract(BigInteger.valueOf(units));
        }
    }

    private void splitIfLarger(UnitRun run, int units) {
        if (run.count() > units) {
            runs.add(runs.indexOf(run) + 1, run.splitAfter(units));
        }
    }

    private static BigDecimal priceOf(List<UnitRun> runs) {
        return runs.stream().map(UnitRun::price).reduce(Money.ZERO, BigDecimal::add);
    }
}
