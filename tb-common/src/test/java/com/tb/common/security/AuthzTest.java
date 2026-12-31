package com.tb.common.security;

import com.tb.common.web.ForbiddenException;
import com.tb.common.web.UnauthorizedException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthzTest {
    @AfterEach
    void clear() {
        AuthContext.clear();
    }

    @Test
    void ownerAndShopOwnerChecks() {
        assertDoesNotThrow(() -> Authz.requireOwner(7L, 7L));
        assertDoesNotThrow(() -> Authz.requireShopOwner(7L, 7L));
        assertThrows(ForbiddenException.class, () -> Authz.requireOwner(7L, 8L));
        assertThrows(ForbiddenException.class, () -> Authz.requireShopOwner(7L, 8L));
    }

    @Test
    void roleCheckUsesAuthContext() {
        assertThrows(ForbiddenException.class, () -> Authz.requireRole("PLATFORM_ADMIN"));
        AuthContext.set(new AuthPrincipal(1L, List.of("BUYER", "MERCHANT")));
        assertDoesNotThrow(() -> Authz.requireRole("MERCHANT"));
        assertThrows(ForbiddenException.class, () -> Authz.requireRole("PLATFORM_ADMIN"));
        assertEquals(1L, AuthContext.userId());
        assertEquals(2, AuthContext.roles().size());
    }

    @Test
    void missingContextIsUnauthorized() {
        assertThrows(UnauthorizedException.class, AuthContext::require);
        assertTrue(AuthContext.roles().isEmpty());
    }
}
