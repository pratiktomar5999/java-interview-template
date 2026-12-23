package com.company.promoengine.engine;

import com.company.promoengine.domain.Cart;
import com.company.promoengine.domain.Money;
import com.company.promoengine.domain.PromotionRule;
import com.company.promoengine.domain.RuleType;
import com.company.promoengine.domain.SpendTier;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
class TieredSpendHandler implements RuleHandler {

    @Override
    public RuleType type() {
        return RuleType.TIERED_SPEND;
    }

    @Override
    public Optional<String> configError(PromotionRule rule) {
        var tiers = rule.discountConfig().tiers();
        if (tiers == null || tiers.isEmpty()) {
            return Optional.of("tiers must be non-empty");
        }
        return tiers.stream()
                .map(TieredSpendHandler::tierError)
                .flatMap(Optional::stream)
                .findFirst();
    }

    @Override
    public Outcome evaluate(PromotionRule rule, Cart cart, CartState state) {
        var base = CartBase.of(rule, state);
        SpendTier selected = null;
        for (SpendTier tier : rule.discountConfig().tiers()) {
            boolean qualifies = tier.minSubtotal().compareTo(base.amount()) <= 0;
            if (qualifies && (selected == null
                    || tier.minSubtotal().compareTo(selected.minSubtotal()) > 0)) {
                selected = tier;
            }
        }
        if (selected == null) {
            return new Outcome.NotMet(
                    "no tier qualifies for eligible subtotal " + Money.format(base.amount()));
        }
        String context = ", tier " + Money.format(selected.minSubtotal());
        if (selected.percentage() != null) {
            return base.grantPercentage(selected.percentage(), context);
        }
        return base.grantAmount(selected.amount(), context);
    }

    private static Optional<String> tierError(SpendTier tier) {
        if (tier.minSubtotal() == null || tier.minSubtotal().signum() < 0) {
            return Optional.of("tier minSubtotal must be >= 0");
        }
        String prefix = "tier " + Money.format(tier.minSubtotal()) + ": ";
        var percentage = tier.percentage();
        var amount = tier.amount();
        if ((percentage == null) == (amount == null)) {
            return Optional.of(prefix + "exactly one of percentage or amount is required");
        }
        if (percentage != null
                && (percentage.signum() <= 0 || percentage.compareTo(Money.ONE_HUNDRED) > 0)) {
            return Optional.of(prefix + "percentage must be > 0 and <= 100");
        }
        if (amount != null && amount.signum() <= 0) {
            return Optional.of(prefix + "amount must be > 0");
        }
        return Optional.empty();
    }
}
