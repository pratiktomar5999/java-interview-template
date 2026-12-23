package com.company.promoengine.engine;

import com.company.promoengine.domain.Cart;
import com.company.promoengine.domain.Money;
import com.company.promoengine.domain.PromotionRule;
import com.company.promoengine.domain.RuleType;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
class CouponPaymentOffHandler implements RuleHandler {

    @Override
    public RuleType type() {
        return RuleType.COUPON_PAYMENT_OFF;
    }

    @Override
    public Optional<String> configError(PromotionRule rule) {
        var coupon = rule.conditions().couponCode();
        if (coupon == null || coupon.isBlank()) {
            return Optional.of("couponCode is required");
        }
        var percentage = rule.discountConfig().percentage();
        var amount = rule.discountConfig().amount();
        if ((percentage == null) == (amount == null)) {
            return Optional.of("exactly one of percentage or amount is required");
        }
        if (percentage != null
                && (percentage.signum() <= 0 || percentage.compareTo(Money.ONE_HUNDRED) > 0)) {
            return Optional.of("percentage must be > 0 and <= 100");
        }
        if (amount != null && amount.signum() <= 0) {
            return Optional.of("amount must be > 0");
        }
        return Optional.empty();
    }

    @Override
    public Outcome evaluate(PromotionRule rule, Cart cart, CartState state) {
        var coupon = rule.conditions().couponCode();
        var payment = rule.conditions().paymentMethod();
        if (!coupon.equalsIgnoreCase(cart.couponCode())) {
            return new Outcome.NotMet("cart coupon does not match " + coupon);
        }
        if (payment != null && !payment.equalsIgnoreCase(cart.paymentMethod())) {
            return new Outcome.NotMet("cart payment method does not match " + payment);
        }
        String context = " with coupon " + coupon + (payment == null ? "" : " and payment " + payment);
        var base = CartBase.of(rule, state);
        var percentage = rule.discountConfig().percentage();
        if (percentage != null) {
            return base.grantPercentage(percentage, context);
        }
        return base.grantAmount(rule.discountConfig().amount(), context);
    }
}
