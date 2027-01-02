package com.tb.common.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class DigestUtilTest {
    @Test
    void sha256IsStable() {
        assertEquals(64, DigestUtil.sha256Hex("abc").length());
        assertEquals(DigestUtil.sha256Hex("abc"), DigestUtil.sha256Hex("abc"));
        assertNotEquals(DigestUtil.sha256Hex("abc"), DigestUtil.sha256Hex("abd"));
    }

    @Test
    void hmacIsStable() {
        String a = DigestUtil.hmacSha256Hex("secret", "data");
        String b = DigestUtil.hmacSha256Hex("secret", "data");
        assertEquals(a, b);
        assertNotEquals(a, DigestUtil.hmacSha256Hex("other", "data"));
    }
}
