package com.company.promoengine.engine;

import com.company.promoengine.domain.BundleComponent;
import com.company.promoengine.domain.Cart;
import com.company.promoengine.domain.Money;
import com.company.promoengine.domain.PromotionRule;
import com.company.promoengine.domain.RuleType;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
class BundleFixedPriceHandler implements RuleHandler {

    private record Consumption(int lineIndex, LineState line, int units) {

        BigDecimal value() {
            return Money.extended(line.item().unitPrice(), units);
        }

        BigDecimal currentPrice() {
            return line.priceOfFirstUnbundled(units);
        }
    }

    @Override
    public RuleType type() {
        return RuleType.BUNDLE_FIXED_PRICE;
    }

    @Override
    public Optional<String> configError(PromotionRule rule) {
        var components = rule.conditions().components();
        if (components == null || components.isEmpty()) {
            return Optional.of("components must be non-empty");
        }
        var seen = new HashSet<String>();
        for (BundleComponent component : components) {
            if (component.sku() == null || component.sku().isBlank() || component.quantity() < 1) {
                return Optional.of("every component needs a sku and a quantity >= 1");
            }
            if (!seen.add(component.sku())) {
                return Optional.of("component sku " + component.sku() + " is repeated");
            }
        }
        var price = rule.discountConfig().bundlePrice();
        return price != null && price.signum() >= 0
                ? Optional.empty()
                : Optional.of("bundlePrice must be >= 0");
    }

    @Override
    public Outcome evaluate(PromotionRule rule, Cart cart, CartState state) {
        var components = rule.conditions().components();
        long bundles = components.stream()
                .mapToLong(component -> available(component, state) / component.quantity())
                .min()
                .orElse(0);
        if (bundles == 0) {
            return new Outcome.NotMet("cart does not contain a complete bundle");
        }

        List<Consumption> consumed = consume(components, bundles, state);
        List<BigDecimal> values = consumed.stream().map(Consumption::value).toList();
        List<BigDecimal> limits = consumed.stream().map(Consumption::currentPrice).toList();
        BigDecimal bundlePrice = rule.discountConfig().bundlePrice();
        BigDecimal value = sum(values);
        BigDecimal savings = value.subtract(bundlePrice.multiply(BigDecimal.valueOf(bundles)))
                .max(Money.ZERO)
                .min(sum(limits));
        List<BigDecimal> shares = allocateWithin(savings, values, limits);

        String reason = bundles + " x bundle at " + Money.format(bundlePrice) + " saving "
                + Money.format(savings) + " on component value " + Money.format(value);
        return new Outcome.Grant(savings, reason, () -> {
            for (int i = 0; i < consumed.size(); i++) {
                consumed.get(i).line().bundle(consumed.get(i).units(), shares.get(i));
            }
        });
    }

    private static long available(BundleComponent component, CartState state) {
        return state.lines().stream()
                .filter(line -> line.item().sku().equals(component.sku()))
                .mapToLong(LineState::unbundledCount)
                .sum();
    }

    private static List<Consumption> consume(
            List<BundleComponent> components, long bundles, CartState state) {
        var consumed = new ArrayList<Consumption>();
        for (BundleComponent component : components) {
            long remaining = component.quantity() * bundles;
            for (int i = 0; i < state.lines().size() && remaining > 0; i++) {
                LineState line = state.lines().get(i);
                if (!line.item().sku().equals(component.sku())) {
                    continue;
                }
                int units = (int) Math.min(remaining, line.unbundledCount());
                if (units > 0) {
                    consumed.add(new Consumption(i, line, units));
                    remaining -= units;
                }
            }
        }
        consumed.sort(Comparator.comparingInt(Consumption::lineIndex));
        return consumed;
    }

    private static List<BigDecimal> allocateWithin(
            BigDecimal savings, List<BigDecimal> weights, List<BigDecimal> limits) {
        List<BigDecimal> shares = new ArrayList<>(PennyCalculations.allocate(savings, weights));
        for (int i = 0; i < shares.size(); i++) {
            shares.set(i, shares.get(i).min(limits.get(i)));
        }
        BigDecimal excess = savings.subtract(sum(shares));
        if (excess.signum() > 0) {
            var room = new ArrayList<BigDecimal>();
            for (int i = 0; i < shares.size(); i++) {
                room.add(limits.get(i).subtract(shares.get(i)));
            }
            var extra = PennyCalculations.allocate(excess, room);
            for (int i = 0; i < shares.size(); i++) {
                shares.set(i, shares.get(i).add(extra.get(i)));
            }
        }
        return shares;
    }

    private static BigDecimal sum(List<BigDecimal> amounts) {
        return amounts.stream().reduce(Money.ZERO, BigDecimal::add);
    }
}
