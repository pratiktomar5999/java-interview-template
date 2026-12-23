package com.company.promoengine.engine;

import static com.company.promoengine.domain.RuleStatus.APPLIED;
import static com.company.promoengine.domain.RuleStatus.SKIPPED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.company.promoengine.domain.AuditEntry;
import com.company.promoengine.domain.BundleComponent;
import com.company.promoengine.domain.Cart;
import com.company.promoengine.domain.CartItem;
import com.company.promoengine.domain.DiscountConfig;
import com.company.promoengine.domain.EvaluationResult;
import com.company.promoengine.domain.ItemizedLine;
import com.company.promoengine.domain.PromotionRule;
import com.company.promoengine.domain.RuleConditions;
import com.company.promoengine.domain.RuleStatus;
import com.company.promoengine.domain.RuleType;
import com.company.promoengine.domain.SpendTier;
import com.company.promoengine.domain.UserTier;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Random;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class DefaultPromotionEngineTest {

    private static final Instant NOW = Instant.parse("2026-03-15T10:00:00Z");
    private static final Instant FROM = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-31T23:59:59Z");

    private final PromotionEngine engine = new DefaultPromotionEngine(List.of(
            new PercentageOffCategoryHandler(),
            new BuyXGetCheapestFreeHandler(),
            new BundleFixedPriceHandler(),
            new TieredSpendHandler(),
            new CartPercentageOffHandler(),
            new CouponPaymentOffHandler()));

    @Test
    void categoryPercentageRoundsEachLineSeparately() {
        var result = evaluate(
                List.of(item("A", "TEA", "1.25", 1), item("B", "TEA", "1.25", 1)),
                category("P", 1, "TEA", "15"));
        assertDiscounts(result, "0.19", "0.19");
    }

    @Test
    void repeatedCategoryRulesUseTheRunningPrice() {
        var result = evaluate(List.of(item("A", "TEA", "100.00", 1)),
                category("P1", 1, "TEA", "10"), category("P2", 2, "TEA", "10"));
        assertGrants(result, "10.00", "9.00");
    }

    @Test
    void categoryCapIsAllocatedByUncappedDiscount() {
        var result = evaluate(
                List.of(item("A", "TEA", "100.00", 1), item("B", "TEA", "100.00", 1),
                        item("C", "TEA", "100.00", 1)),
                cappedCategory("P", 1, "TEA", "10", "10.00"));
        assertDiscounts(result, "3.34", "3.33", "3.33");
    }

    @Test
    void categoryMatchIsCaseSensitive() {
        assertStatuses(evaluate(List.of(item("A", "TEA", "100.00", 1)), category("P", 1, "tea", "10")),
                SKIPPED);
    }

    @Test
    void freesTheCheapestUnitsAcrossSkus() {
        var result = evaluate(List.of(item("A", "X", "10.00", 3), item("B", "X", "5.00", 1)),
                buyGet("P", 1, 1, 1, "A", "B"));
        assertDiscounts(result, "10.00", "5.00");
    }

    @Test
    void incompleteGroupEarnsNothingAndLeftoversStayPaid() {
        assertStatuses(evaluate(List.of(item("A", "X", "10.00", 2)), buyGet("P", 1, 2, 1, "A")), SKIPPED);
        assertGrants(evaluate(List.of(item("A", "X", "10.00", 5)), buyGet("P", 1, 2, 1, "A")), "10.00");
    }

    @Test
    void equalPricesFreeTheEarlierLine() {
        var result = evaluate(List.of(item("B", "X", "10.00", 1), item("A", "X", "10.00", 1)),
                buyGet("P", 1, 1, 1, "A", "B"));
        assertDiscounts(result, "10.00", "0.00");
    }

    @Test
    void unevenLineDiscountLeavesUnitsAtDifferentPrices() {
        var result = evaluate(List.of(item("A", "X", "1.25", 3)),
                category("P1", 1, "X", "15"), buyGet("P2", 2, 2, 1, "A"));
        assertGrants(result, "0.56", "1.06");
    }

    @Test
    void groupSizeDoesNotOverflow() {
        assertStatuses(evaluate(List.of(item("A", "X", "1.00", 5)),
                buyGet("P", 1, Integer.MAX_VALUE, Integer.MAX_VALUE, "A")), SKIPPED);
    }

    @Test
    void bundleLeftoversStayEligibleForLaterItemRules() {
        var result = evaluate(
                List.of(item("LAPTOP", "LAPTOP", "1000.00", 3), item("MOUSE", "ACC", "100.00", 2),
                        item("BAG", "ACC", "50.00", 2)),
                bundle("P1", 1, "1000.00", part("LAPTOP", 1), part("MOUSE", 1), part("BAG", 1)),
                category("P2", 2, "LAPTOP", "10"),
                category("P3", 3, "ACC", "10"));
        assertStatuses(result, APPLIED, APPLIED, SKIPPED);
        assertGrants(result, "300.00", "100.00", "0.00");
        assertDiscounts(result, "360.87", "26.09", "13.04");
    }

    @Test
    void bundledUnitsAreExcludedFromLaterFreeUnitPools() {
        var result = evaluate(List.of(item("A", "X", "10.00", 4)),
                bundle("P1", 1, "15.00", part("A", 2)), buyGet("P2", 2, 1, 1, "A"));
        assertStatuses(result, APPLIED, SKIPPED);
    }

    @Test
    void missingComponentFormsNoBundle() {
        assertStatuses(evaluate(List.of(item("A", "X", "10.00", 4)),
                bundle("P", 1, "5.00", part("A", 1), part("B", 1))), SKIPPED);
    }

    @Test
    void bundleWithoutSavingsDoesNotMarkUnits() {
        var result = evaluate(List.of(item("A", "X", "100.00", 1)),
                bundle("P1", 1, "150.00", part("A", 1)), category("P2", 2, "X", "10"));
        assertStatuses(result, SKIPPED, APPLIED);
    }

    @Test
    void bundlePoolsOneSkuSpreadOverSeveralLines() {
        var result = evaluate(List.of(item("A", "X", "10.00", 1), item("A", "X", "10.00", 2)),
                bundle("P", 1, "15.00", part("A", 2)));
        assertDiscounts(result, "2.50", "2.50");
    }

    @Test
    void bundlePennyTiesFollowRequestOrderNotComponentOrder() {
        var result = evaluate(List.of(item("A", "X", "1.00", 1), item("B", "X", "1.00", 1)),
                bundle("P", 1, "1.99", part("B", 1), part("A", 1)));
        assertDiscounts(result, "0.01", "0.00");
    }

    @Test
    void bundleSavingsUseTheInputUnitPrice() {
        var result = evaluate(List.of(item("A", "X", "1000.00", 1), item("B", "Y", "100.00", 1)),
                category("P1", 1, "X", "10"), bundle("P2", 2, "900.00", part("A", 1), part("B", 1)));
        assertGrants(result, "100.00", "200.00");
    }

    @Test
    void bundleSavingsNeverPushAnAlreadyDiscountedLineBelowZero() {
        var result = evaluate(List.of(item("A", "X", "100.00", 1), item("B", "Y", "100.00", 1)),
                category("P1", 1, "X", "100"), bundle("P2", 2, "50.00", part("A", 1), part("B", 1)));
        assertGrants(result, "100.00", "100.00");
        assertDiscounts(result, "100.00", "100.00");
    }

    @Test
    void itemDiscountCanDropTheCartToALowerTier() {
        var result = evaluate(List.of(item("A", "X", "1000.00", 1)),
                category("P1", 1, "X", "10"),
                tiers("P2", 2, amountTier("1000.00", "200.00"), amountTier("500.00", "50.00")));
        assertGrants(result, "100.00", "50.00");
    }

    @Test
    void highestQualifyingTierWinsRegardlessOfOrderAndFirstWinsTies() {
        var result = evaluate(List.of(item("A", "X", "1000.00", 1)),
                tiers("P", 1, amountTier("100.00", "1.00"), amountTier("1000.00", "20.00"),
                        amountTier("1000.00", "30.00"), amountTier("1000.01", "99.00")));
        assertGrants(result, "20.00");
    }

    @Test
    void fixedAmountIsCappedAtTheBase() {
        var result = evaluate(List.of(item("A", "X", "30.00", 1)),
                tiers("P1", 1, amountTier("0.00", "50.00")), cartPercentage("P2", 2, "10", null));
        assertStatuses(result, APPLIED, SKIPPED);
        assertThat(result.finalTotal()).isEqualByComparingTo("0.00");
    }

    @Test
    void nonStackableCartRuleIgnoresItemDiscountedLines() {
        var items = List.of(item("A", "X", "100.00", 1), item("B", "Y", "100.00", 1));
        assertDiscounts(evaluate(items, category("P1", 1, "X", "10"), cartPercentage("P2", 2, "10", false)),
                "10.00", "10.00");
        assertDiscounts(evaluate(items, category("P1", 1, "X", "10"), cartPercentage("P2", 2, "10", null)),
                "19.00", "10.00");
    }

    @Test
    void nonStackableCartRuleIsSkippedWhenEveryLineIsItemDiscounted() {
        assertStatuses(evaluate(List.of(item("A", "X", "100.00", 1)),
                category("P1", 1, "X", "10"), cartPercentage("P2", 2, "10", false)), APPLIED, SKIPPED);
    }

    @Test
    void cartDiscountDoesNotMakeALineItemDiscounted() {
        var result = evaluate(List.of(item("A", "X", "100.00", 1)),
                cartPercentage("P1", 1, "10", null), cartPercentage("P2", 2, "10", false));
        assertGrants(result, "10.00", "9.00");
    }

    @Test
    void couponAndPaymentIgnoreCaseAndPaymentIsOptional() {
        var items = List.of(item("A", "X", "100.00", 1));
        assertStatuses(evaluate(items,
                coupon("P1", 1, "SAVE", "UPI"), coupon("P2", 2, "save", null),
                coupon("P3", 3, "SAVE", "CARD"), coupon("P4", 4, "OTHER", null)),
                APPLIED, APPLIED, SKIPPED, SKIPPED);
    }

    @Test
    void sortsByPriorityThenIdThenRequestOrder() {
        var result = evaluate(List.of(item("A", "X", "100.00", 1)),
                category("Z", 1, "X", "1"), category("B", 10, "X", "2"),
                category("A", 1, "X", "3"), category("A", 1, "X", "4"));
        assertThat(result.auditTrail()).extracting(AuditEntry::ruleId).containsExactly("A", "A", "Z", "B");
        assertThat(result.auditTrail().getFirst().discountAmount()).isEqualByComparingTo("3.00");
    }

    @Test
    void validityWindowIsInclusiveOnBothEnds() {
        var base = category("P", 1, "X", "10");
        var items = List.of(item("A", "X", "100.00", 1));
        assertStatuses(evaluate(items, window(base, NOW, NOW)), APPLIED);
        assertStatuses(evaluate(items, window(base, NOW.plusNanos(1), TO)), SKIPPED);
        assertStatuses(evaluate(items, window(base, FROM, NOW.minusNanos(1))), SKIPPED);
        var inverted = evaluate(items, window(base, TO, FROM));
        assertStatuses(inverted, SKIPPED);
        assertThat(inverted.auditTrail().getFirst().reason()).contains("is after validTo");
    }

    @Test
    void onlyAnAppliedRuleClaimsItsExclusiveGroup() {
        var result = evaluate(List.of(item("A", "X", "100.00", 1), item("B", "PENNY", "0.01", 1)),
                grouped(category("P1", 1, "MISSING", "10")),
                grouped(category("P2", 2, "X", "0")),
                grouped(category("P3", 3, "PENNY", "10")),
                grouped(category("P4", 4, "X", "10")),
                grouped(category("P5", 5, "X", "10")));
        assertStatuses(result, SKIPPED, SKIPPED, SKIPPED, APPLIED, SKIPPED);
        assertThat(result.auditTrail().get(4).reason()).contains("already claimed");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidRules")
    void invalidConfigurationIsSkipped(String name, PromotionRule rule) {
        var result = evaluate(List.of(item("A", "X", "100.00", 5)), rule);
        assertStatuses(result, SKIPPED);
        assertThat(result.auditTrail().getFirst().reason()).contains("invalid configuration");
    }

    static Stream<Arguments> invalidRules() {
        var rules = new LinkedHashMap<String, PromotionRule>();
        rules.put("percentage missing", category("P", 1, "X", null));
        rules.put("percentage zero", category("P", 1, "X", "0"));
        rules.put("percentage above 100", cartPercentage("P", 1, "100.01", null));
        rules.put("category blank", category("P", 1, " ", "10"));
        rules.put("cap zero", cappedCategory("P", 1, "X", "10", "0.00"));
        rules.put("skus empty", buyGet("P", 1, 1, 1));
        rules.put("sku blank", buyGet("P", 1, 1, 1, "A", " "));
        rules.put("buy zero", buyGet("P", 1, 0, 1, "A"));
        rules.put("free missing", buyGet("P", 1, 1, null, "A"));
        rules.put("components empty", bundle("P", 1, "1.00"));
        rules.put("component repeated", bundle("P", 1, "1.00", part("A", 1), part("A", 2)));
        rules.put("bundle price negative", bundle("P", 1, "-1.00", part("A", 1)));
        rules.put("tiers empty", tiers("P", 1));
        rules.put("tier without benefit", tiers("P", 1, new SpendTier(money("0.00"), null, null)));
        rules.put("tier with both benefits", tiers("P", 1, amountTier("0.00", "1.00"),
                new SpendTier(money("9999.00"), money("1"), money("1.00"))));
        rules.put("coupon missing", coupon("P", 1, null, null));
        return rules.entrySet().stream()
                .map(e -> Arguments.of(e.getKey(), e.getValue()));
    }

    @Test
    void handlesTheLargestQuantityAndPriceExactly() {
        var result = evaluate(
                List.of(item("A", "X", "999999999999.99", Integer.MAX_VALUE),
                        item("B", "Y", "0.01", Integer.MAX_VALUE)),
                category("P1", 1, "X", "33.333"), buyGet("P2", 2, 2, 1, "A", "B"),
                cartPercentage("P3", 3, "7.77", null));
        assertStatuses(result, APPLIED, APPLIED, APPLIED);
    }

    @Test
    void refusesToStartWithoutAHandlerForEveryType() {
        assertThatThrownBy(() -> new DefaultPromotionEngine(List.of(new TieredSpendHandler())))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void invariantsHoldForRandomCartsAndRules() {
        var random = new Random(42);
        int applied = 0;
        for (int i = 0; i < 5_000; i++) {
            var items = new ArrayList<CartItem>();
            for (int n = random.nextInt(5); n >= 0; n--) {
                items.add(item("S" + random.nextInt(3), "C" + random.nextInt(2),
                        cents(random.nextInt(random.nextBoolean() ? 10 : 20_000)), 1 + random.nextInt(9)));
            }
            var rules = new ArrayList<PromotionRule>();
            for (int n = random.nextInt(7); n >= 0; n--) {
                rules.add(randomRule(random, "R" + n));
            }
            applied += (int) evaluate(items, rules.toArray(PromotionRule[]::new)).auditTrail().stream()
                    .filter(entry -> entry.status() == APPLIED)
                    .count();
        }
        assertThat(applied).isGreaterThan(5_000);
    }

    private static PromotionRule randomRule(Random random, String id) {
        int priority = 1 + random.nextInt(4);
        String percentage = cents(1 + random.nextInt(10_000));
        String amount = cents(1 + random.nextInt(5_000));
        Boolean stackable = random.nextBoolean() ? null : random.nextBoolean();
        return switch (random.nextInt(6)) {
            case 0 -> category(id, priority, "C" + random.nextInt(2), percentage);
            case 1 -> cappedCategory(id, priority, "C" + random.nextInt(2), percentage, amount);
            case 2 -> buyGet(id, priority, 1 + random.nextInt(3), 1 + random.nextInt(2), "S0", "S1");
            case 3 -> bundle(id, priority, amount, part("S0", 1 + random.nextInt(2)), part("S1", 1));
            case 4 -> tiers(id, priority, amountTier("0.00", amount),
                    new SpendTier(money("100.00"), money(percentage), null));
            default -> cartPercentage(id, priority, percentage, stackable);
        };
    }

    private EvaluationResult evaluate(List<CartItem> items, PromotionRule... rules) {
        var cart = new Cart("cart", "INR", NOW, UserTier.STANDARD, items, "Save", "upi");
        var result = engine.evaluate(cart, List.of(rules));
        assertInvariants(items, rules.length, result);
        return result;
    }

    private static void assertInvariants(List<CartItem> items, int ruleCount, EvaluationResult result) {
        var lines = result.itemizedBreakdown();
        assertThat(lines).extracting(ItemizedLine::sku)
                .containsExactlyElementsOf(items.stream().map(CartItem::sku).toList());
        assertThat(lines).allSatisfy(line -> {
            assertThat(line.finalExtendedPrice().signum()).isNotNegative();
            assertThat(line.discount().signum()).isNotNegative();
            assertThat(line.finalExtendedPrice().scale()).isEqualTo(2);
            assertThat(line.discount().scale()).isEqualTo(2);
            assertThat(line.originalExtendedPrice().subtract(line.discount()))
                    .isEqualTo(line.finalExtendedPrice());
        });
        assertThat(result.originalSubtotal()).isEqualTo(sum(lines, ItemizedLine::originalExtendedPrice));
        assertThat(result.finalTotal()).isEqualTo(sum(lines, ItemizedLine::finalExtendedPrice));
        assertThat(result.totalDiscount())
                .isEqualTo(result.originalSubtotal().subtract(result.finalTotal()))
                .isEqualTo(sum(lines, ItemizedLine::discount))
                .isEqualTo(sum(result.auditTrail(), AuditEntry::discountAmount));
        assertThat(result.auditTrail()).hasSize(ruleCount).allSatisfy(entry -> {
            assertThat(entry.reason()).isNotBlank();
            assertThat(entry.discountAmount().signum()).isEqualTo(entry.status() == APPLIED ? 1 : 0);
        });
    }

    private static <T> BigDecimal sum(List<T> values, Function<T, BigDecimal> amount) {
        return values.stream().map(amount).reduce(money("0.00"), BigDecimal::add);
    }

    private static void assertDiscounts(EvaluationResult result, String... expected) {
        assertThat(result.itemizedBreakdown()).extracting(ItemizedLine::discount)
                .containsExactlyElementsOf(Arrays.stream(expected).map(BigDecimal::new).toList());
    }

    private static void assertGrants(EvaluationResult result, String... expected) {
        assertThat(result.auditTrail()).extracting(AuditEntry::discountAmount)
                .containsExactlyElementsOf(Arrays.stream(expected).map(BigDecimal::new).toList());
    }

    private static void assertStatuses(EvaluationResult result, RuleStatus... expected) {
        assertThat(result.auditTrail()).extracting(AuditEntry::status).containsExactly(expected);
    }

    private static CartItem item(String sku, String category, String price, int quantity) {
        return new CartItem(sku, category, money(price), quantity);
    }

    private static PromotionRule category(String id, int priority, String category, String percentage) {
        return cappedCategory(id, priority, category, percentage, null);
    }

    private static PromotionRule cappedCategory(
            String id, int priority, String category, String percentage, String cap) {
        return rule(id, priority, RuleType.PERCENTAGE_OFF_CATEGORY, null,
                new RuleConditions(category, null, null, null, null),
                new DiscountConfig(money(percentage), null, null, null, money(cap), null, null));
    }

    private static PromotionRule buyGet(
            String id, int priority, Integer buy, Integer free, String... skus) {
        return rule(id, priority, RuleType.BUY_X_GET_CHEAPEST_FREE, null,
                new RuleConditions(null, List.of(skus), null, null, null),
                new DiscountConfig(null, null, buy, free, null, null, null));
    }

    private static PromotionRule bundle(
            String id, int priority, String price, BundleComponent... components) {
        return rule(id, priority, RuleType.BUNDLE_FIXED_PRICE, null,
                new RuleConditions(null, null, null, null, List.of(components)),
                new DiscountConfig(null, null, null, null, null, money(price), null));
    }

    private static PromotionRule tiers(String id, int priority, SpendTier... tiers) {
        return rule(id, priority, RuleType.TIERED_SPEND, null,
                new RuleConditions(null, null, null, null, null),
                new DiscountConfig(null, null, null, null, null, null, List.of(tiers)));
    }

    private static PromotionRule cartPercentage(
            String id, int priority, String percentage, Boolean stackable) {
        return rule(id, priority, RuleType.CART_PERCENTAGE_OFF, stackable,
                new RuleConditions(null, null, null, null, null),
                new DiscountConfig(money(percentage), null, null, null, null, null, null));
    }

    private static PromotionRule coupon(String id, int priority, String code, String payment) {
        return rule(id, priority, RuleType.COUPON_PAYMENT_OFF, null,
                new RuleConditions(null, null, code, payment, null),
                new DiscountConfig(null, money("5.00"), null, null, null, null, null));
    }

    private static PromotionRule rule(String id, int priority, RuleType type, Boolean stackable,
            RuleConditions conditions, DiscountConfig config) {
        return new PromotionRule(
                id, "Rule " + id, type, priority, null, stackable, FROM, TO, conditions, config);
    }

    private static PromotionRule window(PromotionRule rule, Instant from, Instant to) {
        return new PromotionRule(rule.id(), rule.name(), rule.type(), rule.priority(),
                rule.exclusiveGroup(), rule.stackableWithItemPromos(), from, to,
                rule.conditions(), rule.discountConfig());
    }

    private static PromotionRule grouped(PromotionRule rule) {
        return new PromotionRule(rule.id(), rule.name(), rule.type(), rule.priority(),
                "GROUP", rule.stackableWithItemPromos(), rule.validFrom(), rule.validTo(),
                rule.conditions(), rule.discountConfig());
    }

    private static BundleComponent part(String sku, int quantity) {
        return new BundleComponent(sku, quantity);
    }

    private static SpendTier amountTier(String minimum, String amount) {
        return new SpendTier(money(minimum), null, money(amount));
    }

    private static BigDecimal money(String amount) {
        return amount == null ? null : new BigDecimal(amount);
    }

    private static String cents(int cents) {
        return BigDecimal.valueOf(cents, 2).toPlainString();
    }
}
