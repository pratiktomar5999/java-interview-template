package com.company.promoengine.engine;

import com.company.promoengine.domain.Cart;
import com.company.promoengine.domain.PromotionRule;
import com.company.promoengine.domain.RuleType;
import java.util.Optional;

interface RuleHandler {

    RuleType type();

    Optional<String> configError(PromotionRule rule);

    Outcome evaluate(PromotionRule rule, Cart cart, CartState state);
}
