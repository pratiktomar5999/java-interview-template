package com.company.promoengine.engine;

import com.company.promoengine.domain.AuditEntry;
import com.company.promoengine.domain.Cart;
import com.company.promoengine.domain.EvaluationResult;
import com.company.promoengine.domain.ItemizedLine;
import com.company.promoengine.domain.Money;
import com.company.promoengine.domain.PromotionRule;
import com.company.promoengine.domain.RuleStatus;
import com.company.promoengine.domain.RuleType;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.springframework.stereotype.Component;

@Component
public class DefaultPromotionEngine implements PromotionEngine {

    private static final Comparator<PromotionRule> EVALUATION_ORDER =
            Comparator.comparingInt(PromotionRule::priority).thenComparing(PromotionRule::id);

    private final Map<RuleType, RuleHandler> handlers = new EnumMap<>(RuleType.class);

    DefaultPromotionEngine(List<RuleHandler> handlers) {
        for (RuleHandler handler : handlers) {
            if (this.handlers.put(handler.type(), handler) != null) {
                throw new IllegalStateException("More than one handler for " + handler.type());
            }
        }
        for (RuleType type : RuleType.values()) {
            if (!this.handlers.containsKey(type)) {
                throw new IllegalStateException("No handler for " + type);
            }
        }
    }

    @Override
    public EvaluationResult evaluate(Cart cart, List<PromotionRule> promotions) {
        Objects.requireNonNull(cart, "cart");
        Objects.requireNonNull(promotions, "promotions");

        var state = CartState.of(cart);
        var claimedGroups = new HashSet<String>();
        var audit = new ArrayList<AuditEntry>();
        for (PromotionRule rule : promotions.stream().sorted(EVALUATION_ORDER).toList()) {
            audit.add(evaluateRule(rule, cart, state, claimedGroups));
        }
        return toResult(cart, state, audit);
    }

    private AuditEntry evaluateRule(
            PromotionRule rule, Cart cart, CartState state, Set<String> claimedGroups) {
        var now = cart.evaluationTimestamp();
        if (rule.validFrom().isAfter(rule.validTo())) {
            return skipped(rule, "validFrom " + rule.validFrom() + " is after validTo " + rule.validTo());
        }
        if (now.isBefore(rule.validFrom()) || now.isAfter(rule.validTo())) {
            return skipped(rule, "evaluationTimestamp " + now + " outside validity window ["
                    + rule.validFrom() + ", " + rule.validTo() + "]");
        }
        String group = rule.exclusiveGroup();
        boolean grouped = group != null && !group.isBlank();
        if (grouped && claimedGroups.contains(group)) {
            return skipped(rule, "exclusive group " + group + " already claimed");
        }

        var handler = handlers.get(rule.type());
        var configError = handler.configError(rule);
        if (configError.isPresent()) {
            return skipped(rule, "invalid configuration: " + configError.get());
        }

        return switch (handler.evaluate(rule, cart, state)) {
            case Outcome.NotMet notMet -> skipped(rule, notMet.reason());
            case Outcome.Grant grant when grant.amount().signum() <= 0 ->
                    skipped(rule, "computed discount is 0.00");
            case Outcome.Grant grant -> {
                grant.effect().run();
                if (grouped) {
                    claimedGroups.add(group);
                }
                yield entry(rule, RuleStatus.APPLIED, grant.amount(), "Applied: " + grant.reason());
            }
        };
    }

    private static AuditEntry skipped(PromotionRule rule, String reason) {
        return entry(rule, RuleStatus.SKIPPED, Money.ZERO, "Skipped: " + reason);
    }

    private static AuditEntry entry(
            PromotionRule rule, RuleStatus status, BigDecimal discount, String reason) {
        return new AuditEntry(rule.id(), rule.name(), rule.type(), status, discount, reason);
    }

    private static EvaluationResult toResult(Cart cart, CartState state, List<AuditEntry> audit) {
        var lines = state.lines().stream().map(DefaultPromotionEngine::toLine).toList();
        return new EvaluationResult(
                cart.cartId(),
                cart.currency(),
                sum(lines, ItemizedLine::originalExtendedPrice),
                sum(lines, ItemizedLine::discount),
                sum(lines, ItemizedLine::finalExtendedPrice),
                lines,
                audit);
    }

    private static ItemizedLine toLine(LineState line) {
        var item = line.item();
        var original = Money.extended(item.unitPrice(), item.quantity());
        var current = line.currentPrice();
        return new ItemizedLine(
                item.sku(),
                item.category(),
                item.quantity(),
                Money.of(item.unitPrice()),
                original,
                original.subtract(current),
                current);
    }

    private static BigDecimal sum(List<ItemizedLine> lines, Function<ItemizedLine, BigDecimal> amount) {
        return lines.stream().map(amount).reduce(Money.ZERO, BigDecimal::add);
    }
}
