package com.company.promoengine.engine;

import com.company.promoengine.domain.Cart;
import com.company.promoengine.domain.Money;
import com.company.promoengine.domain.PromotionRule;
import com.company.promoengine.domain.RuleType;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
class CartPercentageOffHandler implements RuleHandler {

    @Override
    public RuleType type() {
        return RuleType.CART_PERCENTAGE_OFF;
    }

    @Override
    public Optional<String> configError(PromotionRule rule) {
        var percentage = rule.discountConfig().percentage();
        if (percentage == null || percentage.signum() <= 0 || percentage.compareTo(Money.ONE_HUNDRED) > 0) {
            return Optional.of("percentage must be > 0 and <= 100");
        }
        return Optional.empty();
    }

    @Override
    public Outcome evaluate(PromotionRule rule, Cart cart, CartState state) {
        return CartBase.of(rule, state).grantPercentage(rule.discountConfig().percentage(), "");
    }
}
