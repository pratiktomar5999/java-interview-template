package com.company.promoengine.engine;

import com.company.promoengine.domain.Money;
import com.company.promoengine.domain.PromotionRule;
import java.math.BigDecimal;
import java.util.List;

record CartBase(List<LineState> lines, BigDecimal amount) {

    static CartBase of(PromotionRule rule, CartState state) {
        boolean stackable = !Boolean.FALSE.equals(rule.stackableWithItemPromos());
        var lines = state.lines().stream()
                .filter(line -> stackable || !line.itemDiscounted())
                .toList();
        var amount = lines.stream().map(LineState::currentPrice).reduce(Money.ZERO, BigDecimal::add);
        return new CartBase(lines, amount);
    }

    Outcome grantPercentage(BigDecimal percentage, String context) {
        BigDecimal discount = amount.multiply(percentage)
                .divide(Money.ONE_HUNDRED, Money.SCALE, Money.ROUNDING)
                .min(amount);
        return grant(discount, percentage.stripTrailingZeros().toPlainString() + "%", context);
    }

    Outcome grantAmount(BigDecimal fixedAmount, String context) {
        return grant(fixedAmount.min(amount), Money.format(fixedAmount), context);
    }

    private Outcome grant(BigDecimal discount, String label, String context) {
        if (amount.signum() == 0) {
            return new Outcome.NotMet("no eligible subtotal remains");
        }
        List<BigDecimal> shares = PennyCalculations.allocate(
                discount, lines.stream().map(LineState::currentPrice).toList());
        String reason = label + " off eligible subtotal " + Money.format(amount) + context;
        return new Outcome.Grant(discount, reason, () -> {
            for (int i = 0; i < lines.size(); i++) {
                lines.get(i).discountAll(shares.get(i));
            }
        });
    }
}
