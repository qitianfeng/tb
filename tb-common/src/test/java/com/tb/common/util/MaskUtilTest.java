package com.tb.common.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MaskUtilTest {
    @Test
    void masksMiddleFour() {
        assertEquals("138****0001", MaskUtil.maskPhone("13800000001"));
        assertEquals("****", MaskUtil.maskPhone("123"));
        assertEquals("****", MaskUtil.maskPhone(null));
    }
}
