package com.company.promoengine.engine;

import com.company.promoengine.domain.Cart;
import com.company.promoengine.domain.Money;
import com.company.promoengine.domain.PromotionRule;
import com.company.promoengine.domain.RuleType;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
class BuyXGetCheapestFreeHandler implements RuleHandler {

    private record PooledRun(LineState line, UnitRun run) {
    }

    private record FreeUnits(LineState line, UnitRun run, int count) {
    }

    @Override
    public RuleType type() {
        return RuleType.BUY_X_GET_CHEAPEST_FREE;
    }

    @Override
    public Optional<String> configError(PromotionRule rule) {
        var skus = rule.conditions().skus();
        if (skus == null || skus.isEmpty() || skus.stream().anyMatch(String::isBlank)) {
            return Optional.of("skus must be non-empty with no blank entries");
        }
        var buy = rule.discountConfig().buyQuantity();
        var free = rule.discountConfig().freeQuantity();
        if (buy == null || buy < 1 || free == null || free < 1) {
            return Optional.of("buyQuantity and freeQuantity must be >= 1");
        }
        return Optional.empty();
    }

    @Override
    public Outcome evaluate(PromotionRule rule, Cart cart, CartState state) {
        var skus = rule.conditions().skus();
        int buy = rule.discountConfig().buyQuantity();
        int free = rule.discountConfig().freeQuantity();

        var pool = new ArrayList<PooledRun>();
        for (LineState line : state.lines()) {
            if (skus.contains(line.item().sku())) {
                line.unbundledRuns().forEach(run -> pool.add(new PooledRun(line, run)));
            }
        }
        pool.sort(Comparator.comparing(pooled -> pooled.run().unitPrice()));

        long units = pool.stream().mapToLong(pooled -> pooled.run().count()).sum();
        long groupSize = (long) buy + free;
        long freeUnits = units / groupSize * free;
        if (freeUnits == 0) {
            return new Outcome.NotMet(units + " eligible units, " + groupSize + " needed");
        }

        List<FreeUnits> freed = cheapest(pool, freeUnits);
        BigDecimal total = freed.stream()
                .map(f -> Money.extended(f.run().unitPrice(), f.count()))
                .reduce(Money.ZERO, BigDecimal::add);
        String reason = "buy " + buy + " get " + free + " free, cheapest " + freeUnits + " of " + units
                + " units free";
        return new Outcome.Grant(total, reason,
                () -> freed.forEach(f -> f.line().free(f.run(), f.count())));
    }

    private static List<FreeUnits> cheapest(List<PooledRun> sortedPool, long freeUnits) {
        var freed = new ArrayList<FreeUnits>();
        long remaining = freeUnits;
        for (PooledRun pooled : sortedPool) {
            if (remaining == 0) {
                break;
            }
            int count = (int) Math.min(remaining, pooled.run().count());
            freed.add(new FreeUnits(pooled.line(), pooled.run(), count));
            remaining -= count;
        }
        return freed;
    }
}
