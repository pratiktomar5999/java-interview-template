package com.company.promoengine.engine;

import com.company.promoengine.domain.Cart;
import com.company.promoengine.domain.Money;
import com.company.promoengine.domain.PromotionRule;
import com.company.promoengine.domain.RuleType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
class PercentageOffCategoryHandler implements RuleHandler {

    @Override
    public RuleType type() {
        return RuleType.PERCENTAGE_OFF_CATEGORY;
    }

    @Override
    public Optional<String> configError(PromotionRule rule) {
        var category = rule.conditions().category();
        if (category == null || category.isBlank()) {
            return Optional.of("category is required");
        }
        var percentage = rule.discountConfig().percentage();
        if (percentage == null || percentage.signum() <= 0 || percentage.compareTo(Money.ONE_HUNDRED) > 0) {
            return Optional.of("percentage must be > 0 and <= 100");
        }
        var cap = rule.discountConfig().maxDiscountAmount();
        if (cap != null && cap.signum() <= 0) {
            return Optional.of("maxDiscountAmount must be > 0");
        }
        return Optional.empty();
    }

    @Override
    public Outcome evaluate(PromotionRule rule, Cart cart, CartState state) {
        var category = rule.conditions().category();
        var percentage = rule.discountConfig().percentage();
        var cap = rule.discountConfig().maxDiscountAmount();

        List<LineState> lines = state.lines().stream()
                .filter(line -> line.item().category().equals(category))
                .filter(line -> line.unbundledCount() > 0)
                .toList();
        if (lines.isEmpty()) {
            return new Outcome.NotMet("no eligible items in category " + category);
        }

        List<BigDecimal> uncapped = lines.stream()
                .map(line -> percentOf(line.unbundledPrice(), percentage))
                .toList();
        BigDecimal uncappedTotal = uncapped.stream().reduce(Money.ZERO, BigDecimal::add);
        boolean capped = cap != null && uncappedTotal.compareTo(cap) > 0;
        BigDecimal total = capped ? cap : uncappedTotal;
        List<BigDecimal> discounts = capped ? PennyCalculations.allocate(cap, uncapped) : uncapped;

        String reason = percentage.stripTrailingZeros().toPlainString() + "% off category " + category
                + (capped ? ", capped at " + Money.format(cap) : "");
        return new Outcome.Grant(total, reason, () -> {
            for (int i = 0; i < lines.size(); i++) {
                lines.get(i).discountUnbundled(discounts.get(i));
            }
        });
    }

    private static BigDecimal percentOf(BigDecimal price, BigDecimal percentage) {
        return price.multiply(percentage)
                .divide(Money.ONE_HUNDRED, Money.SCALE, Money.ROUNDING)
                .min(price);
    }
}
