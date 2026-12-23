# Decisions

## 1. Rule engine pattern and extensibility

How would you add a new rule type without modifying existing rule classes?

Strategy pattern: each rule type has its own `RuleHandler`, which Spring injects and `DefaultPromotionEngine` looks up by `RuleType`. To add a type, add an enum value and one `@Component` handler, plus domain, DTO and mapper fields if it needs new inputs.

The engine owns ordering, validity windows, exclusive groups and the audit. Handlers validate their own fields and return an `Outcome`; the engine changes the cart only when a rule applies, so a skipped rule has no side effects.

## 2. Precision and rounding choices

Where did you round, and why does that keep every line and the cart total at or above `0.00`?

Percentages are rounded once, `HALF_UP` to 2 decimals: per line for category rules, per cart for cart rules. Discounts are split in whole cents with the largest-remainder method, using `BigInteger` to avoid overflow.

No grant exceeds its eligible base and no share exceeds its line's current price, so no line or total can go negative.

## 3. Edge cases handled vs deferred

Which edge cases did you handle inside the 2-hour cap, and which did you deliberately leave out?

**Handled and tested:** bundle leftovers, free units across SKUs, tier downgrades, non-stackable cart rules, capped category discounts, one-cent ties, inclusive windows, invalid configuration, very large quantities, and the accounting invariants on 5,000 generated carts.

**My choices where the README was open:**

- Bundle savings use the input `unitPrice`, capped at the units' current price.
- A SKU on several cart lines is pooled for bundles, in request order.
- A coupon rule with both `percentage` and `amount` is invalid.
- A rule with a `null` entry in `tiers` or `components` is `SKIPPED` as invalid configuration.

**Left out:** the starter's bean validation returns HTTP 400 for a blank component SKU, a zero component quantity or a negative tier `minSubtotal`, where the README says `SKIPPED`. I kept that API behaviour; the engine itself skips such rules.

## 4. AI usage note

Name one place an AI assistant accelerated you, and one place you corrected or override its suggestion.

AI assistant accelerated this
Asked cluade to wrote the engine to handle cases bundle leftovers, free units across SKUs, tier downgrades, non-stackable cart rules, capped category discounts, one-cent ties, inclusive windows, invalid configuration in individual promotion handlers.It suggested the implementation of states i.e CardState and LineState.

Where I created
I first established the base LLD and used it as the foundation for implementation.
I reviewed and refined the suggested state-management approach and ensured that the final implementation followed the intended separation of responsibilities between the engine and individual rule handlers.