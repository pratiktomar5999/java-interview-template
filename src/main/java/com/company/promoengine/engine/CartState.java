package com.company.promoengine.engine;

import com.company.promoengine.domain.Cart;
import java.util.List;

record CartState(List<LineState> lines) {

    static CartState of(Cart cart) {
        return new CartState(cart.items().stream().map(LineState::new).toList());
    }
}
