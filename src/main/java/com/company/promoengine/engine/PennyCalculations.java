package com.company.promoengine.engine;

import com.company.promoengine.domain.Money;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

final class PennyCalculations {

    private PennyCalculations() {
    }

    static List<BigDecimal> allocate(BigDecimal total, List<BigDecimal> weights) {
        BigInteger totalCents = toCents(total);
        List<BigInteger> weightCents = weights.stream().map(PennyCalculations::toCents).toList();
        BigInteger weightSum = weightCents.stream().reduce(BigInteger.ZERO, BigInteger::add);
        if (totalCents.signum() < 0 || totalCents.compareTo(weightSum) > 0) {
            throw new IllegalArgumentException("Cannot allocate " + total + " across weights " + weights);
        }
        if (totalCents.signum() == 0) {
            return weights.stream().map(weight -> Money.ZERO).toList();
        }

        var shares = new ArrayList<BigInteger>();
        var remainders = new ArrayList<BigInteger>();
        BigInteger leftover = totalCents;
        for (BigInteger weight : weightCents) {
            BigInteger[] division = totalCents.multiply(weight).divideAndRemainder(weightSum);
            shares.add(division[0]);
            remainders.add(division[1]);
            leftover = leftover.subtract(division[0]);
        }

        IntStream.range(0, shares.size())
                .boxed()
                .filter(i -> shares.get(i).compareTo(weightCents.get(i)) < 0)
                .sorted(Comparator.comparing((Integer i) -> remainders.get(i)).reversed())
                .limit(leftover.intValueExact())
                .forEach(i -> shares.set(i, shares.get(i).add(BigInteger.ONE)));

        return shares.stream().map(PennyCalculations::toMoney).toList();
    }

    static BigInteger toCents(BigDecimal money) {
        return money.movePointRight(Money.SCALE).toBigIntegerExact();
    }

    static BigDecimal toMoney(BigInteger cents) {
        return new BigDecimal(cents, Money.SCALE);
    }
}
