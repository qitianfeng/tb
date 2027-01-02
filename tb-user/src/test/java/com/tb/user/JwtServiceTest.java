package com.tb.user;

import com.tb.common.web.UnauthorizedException;
import com.tb.user.service.JwtService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {
    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    @Test
    void issueAndParse() {
        JwtService jwt = new JwtService(SECRET, 7200);
        String token = jwt.issue(10001L, List.of("BUYER"));
        assertNotNull(token);
        JwtService.Payload payload = jwt.parse(token);
        assertEquals(10001L, payload.userId());
        assertEquals(List.of("BUYER"), payload.roles());
        assertEquals(7200, payload.exp() - payload.iat());
    }

    @Test
    void rejectsTamperedAndExpiredTokens() {
        JwtService jwt = new JwtService(SECRET, 7200);
        String token = jwt.issue(1L, List.of("BUYER"));
        String tampered = token.substring(0, token.length() - 2) + "xx";
        assertThrows(UnauthorizedException.class, () -> jwt.parse(tampered));
        assertThrows(UnauthorizedException.class, () -> jwt.parse("not-a-token"));
        JwtService expired = new JwtService(SECRET, -10);
        String old = expired.issue(1L, List.of("BUYER"));
        assertThrows(UnauthorizedException.class, () -> jwt.parse(old));
    }

    @Test
    void rejectsShortSecret() {
        assertThrows(IllegalStateException.class, () -> new JwtService("short", 7200));
    }
}
