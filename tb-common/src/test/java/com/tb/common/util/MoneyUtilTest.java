package com.tb.common.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MoneyUtilTest {
    @Test
    void multipliesExactCents() {
        assertEquals(0L, MoneyUtil.multiply(0L, 5));
        assertEquals(5997L, MoneyUtil.multiply(1999L, 3));
        assertEquals(-300L, MoneyUtil.multiply(-100L, 3));
    }

    @Test
    void overflowFailsFast() {
        assertThrows(ArithmeticException.class, () -> MoneyUtil.multiply(Long.MAX_VALUE, 2));
    }
}
