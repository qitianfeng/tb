package com.tb.app;

import com.tb.app.security.AdminRoleInterceptor;
import com.tb.common.security.AuthContext;
import com.tb.common.security.AuthPrincipal;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.UnauthorizedException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminRoleInterceptorTest {
    private final AdminRoleInterceptor interceptor = new AdminRoleInterceptor();

    @AfterEach
    void clear() {
        AuthContext.clear();
    }

    private static MockHttpServletRequest request(String pattern) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, pattern);
        return req;
    }

    @Test
    void adminPatternRequiresPlatformAdminRole() {
        MockHttpServletRequest req = request("/api/admin/shops");
        AuthContext.set(new AuthPrincipal(1L, List.of("BUYER", "MERCHANT")));
        assertThrows(ForbiddenException.class,
                () -> interceptor.preHandle(req, new MockHttpServletResponse(), new Object()));

        AuthContext.clear();
        assertThrows(UnauthorizedException.class,
                () -> interceptor.preHandle(req, new MockHttpServletResponse(), new Object()));

        AuthContext.set(new AuthPrincipal(2L, List.of("PLATFORM_ADMIN")));
        assertTrue(interceptor.preHandle(req, new MockHttpServletResponse(), new Object()));
    }

    @Test
    void corsPreflightPassesWithoutAuthentication() {
        MockHttpServletRequest req = request("/api/admin/shops");
        req.setMethod("OPTIONS");
        assertTrue(interceptor.preHandle(req, new MockHttpServletResponse(), new Object()));
    }

    @Test
    void nonAdminPatternPassesWithoutAuthentication() {
        assertTrue(interceptor.preHandle(request("/api/products/search"),
                new MockHttpServletResponse(), new Object()));
        assertTrue(interceptor.preHandle(request("/api/merchant/products"),
                new MockHttpServletResponse(), new Object()));
    }
}
