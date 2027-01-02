package com.tb.common.util;

public final class MoneyUtil {
    private MoneyUtil() {}

    public static long multiply(long priceCents, int quantity) {
        return Math.multiplyExact(priceCents, (long) quantity);
    }
}
