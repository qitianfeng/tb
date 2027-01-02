package com.tb.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tb.app.security.AuthFilter;
import com.tb.common.security.AuthContext;
import com.tb.common.security.AuthPrincipal;
import com.tb.common.security.JwtConstants;
import com.tb.common.web.NotFoundException;
import com.tb.common.web.UnauthorizedException;
import com.tb.shop.domain.Shop;
import com.tb.shop.service.ShopService;
import com.tb.user.domain.User;
import com.tb.user.service.JwtService;
import com.tb.user.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthFilterTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private JwtService jwtService;
    private UserService userService;
    private ShopService shopService;
    private AuthFilter filter;

    @BeforeEach
    void setUp() {
        jwtService = mock(JwtService.class);
        userService = mock(UserService.class);
        shopService = mock(ShopService.class);
        filter = new AuthFilter(jwtService, userService, shopService, MAPPER);
    }

    private static MockHttpServletRequest request(String method, String path) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setMethod(method);
        req.setRequestURI(path);
        return req;
    }

    private boolean call(MockHttpServletRequest req, MockHttpServletResponse resp) throws Exception {
        AtomicBoolean called = new AtomicBoolean();
        filter.doFilter(req, resp, (r, s) -> called.set(true));
        return called.get();
    }

    private void authenticate(String token, String status, String... roles) {
        when(jwtService.parse(token)).thenReturn(new JwtService.Payload(1L, List.of(roles), 0, 0));
        User user = new User();
        user.id = 1L;
        user.status = status;
        when(userService.requireUser(1L)).thenReturn(user);
        when(userService.roles(1L)).thenReturn(List.of(roles));
    }

    private static int bodyCode(MockHttpServletResponse resp) throws Exception {
        JsonNode node = MAPPER.readTree(resp.getContentAsString());
        return node.path("code").asInt();
    }

    @Test
    void publicPathsAndNonApiPathsPassWithoutToken() throws Exception {
        String[][] cases = {
                {"POST", "/api/auth/register"}, {"POST", "/api/auth/login"},
                {"GET", "/api/categories/tree"}, {"GET", "/api/products"},
                {"GET", "/api/products/10"}, {"POST", "/api/payments/notify"},
                {"GET", "/actuator/health"}, {"GET", "/actuator/health/liveness"},
                {"GET", "/api/_demo/ok"}, {"GET", "/error"},
                {"OPTIONS", "/api/orders"}, {"GET", "/index.html"}
        };
        for (String[] c : cases) {
            MockHttpServletResponse resp = new MockHttpServletResponse();
            assertTrue(call(request(c[0], c[1]), resp), c[0] + " " + c[1]);
            verify(jwtService, never()).parse(org.mockito.ArgumentMatchers.anyString());
        }
    }

    @Test
    void protectedPathWithoutTokenReturns401AndDoesNotContinue() throws Exception {
        MockHttpServletResponse resp = new MockHttpServletResponse();
        boolean called = call(request("GET", "/api/orders"), resp);
        assertTrue(!called);
        assertEquals(401, resp.getStatus());
        assertEquals(40100, bodyCode(resp));
    }

    @Test
    void invalidTokenOrInactiveUserReturns401() throws Exception {
        MockHttpServletRequest req = request("GET", "/api/orders");
        req.addHeader(JwtConstants.HEADER, "Bearer bad");
        when(jwtService.parse("bad")).thenThrow(new UnauthorizedException("bad"));
        MockHttpServletResponse resp = new MockHttpServletResponse();
        assertTrue(!call(req, resp));
        assertEquals(401, resp.getStatus());
        assertEquals(40100, bodyCode(resp));

        MockHttpServletRequest req2 = request("GET", "/api/orders");
        req2.addHeader(JwtConstants.HEADER, "Basic abc");
        MockHttpServletResponse resp2 = new MockHttpServletResponse();
        assertTrue(!call(req2, resp2));
        assertEquals(401, resp2.getStatus());

        authenticate("tok", "DISABLED", "BUYER");
        MockHttpServletRequest req3 = request("GET", "/api/orders");
        req3.addHeader(JwtConstants.HEADER, "Bearer tok");
        MockHttpServletResponse resp3 = new MockHttpServletResponse();
        assertTrue(!call(req3, resp3));
        assertEquals(401, resp3.getStatus());

        when(userService.requireUser(1L)).thenThrow(new NotFoundException("用户不存在"));
        MockHttpServletRequest req4 = request("GET", "/api/orders");
        req4.addHeader(JwtConstants.HEADER, "Bearer tok");
        MockHttpServletResponse resp4 = new MockHttpServletResponse();
        assertTrue(!call(req4, resp4));
        assertEquals(401, resp4.getStatus());
    }

    @Test
    void validTokenSetsPrincipalAndClearsContextAfterChain() throws Exception {
        authenticate("tok", "ACTIVE", "BUYER");
        MockHttpServletRequest req = request("GET", "/api/orders");
        req.addHeader(JwtConstants.HEADER, "Bearer tok");
        MockHttpServletResponse resp = new MockHttpServletResponse();
        AtomicBoolean called = new AtomicBoolean();
        AuthPrincipal[] seen = new AuthPrincipal[1];
        filter.doFilter(req, resp, (r, s) -> {
            called.set(true);
            seen[0] = AuthContext.current();
            seen[0] = new AuthPrincipal(seen[0].userId(), seen[0].roles());
        });
        assertTrue(called.get());
        assertNotNull(req.getAttribute(JwtConstants.ATTR_PRINCIPAL));
        assertEquals(1L, ((AuthPrincipal) req.getAttribute(JwtConstants.ATTR_PRINCIPAL)).userId());
        assertNull(AuthContext.current());
    }

    @Test
    void adminPathRequiresPlatformAdminRole() throws Exception {
        authenticate("tok", "ACTIVE", "BUYER", "MERCHANT");
        MockHttpServletRequest req = request("GET", "/api/admin/dashboard");
        req.addHeader(JwtConstants.HEADER, "Bearer tok");
        MockHttpServletResponse resp = new MockHttpServletResponse();
        assertTrue(!call(req, resp));
        assertEquals(403, resp.getStatus());
        assertEquals(40300, bodyCode(resp));
        assertNull(AuthContext.current());

        authenticate("tok", "ACTIVE", "PLATFORM_ADMIN");
        MockHttpServletRequest req2 = request("GET", "/api/admin/dashboard");
        req2.addHeader(JwtConstants.HEADER, "Bearer tok");
        assertTrue(call(req2, new MockHttpServletResponse()));
    }

    @Test
    void merchantPathRequiresRoleAndActiveShop() throws Exception {
        authenticate("tok", "ACTIVE", "BUYER");
        MockHttpServletRequest req = request("GET", "/api/merchant/orders");
        req.addHeader(JwtConstants.HEADER, "Bearer tok");
        MockHttpServletResponse resp = new MockHttpServletResponse();
        assertTrue(!call(req, resp));
        assertEquals(403, resp.getStatus());
        assertEquals(40300, bodyCode(resp));

        authenticate("tok", "ACTIVE", "MERCHANT");
        when(shopService.requireActiveByOwner(1L)).thenThrow(new RuntimeException("店铺未开通"));
        MockHttpServletRequest req2 = request("GET", "/api/merchant/orders");
        req2.addHeader(JwtConstants.HEADER, "Bearer tok");
        MockHttpServletResponse resp2 = new MockHttpServletResponse();
        assertTrue(!call(req2, resp2));
        assertEquals(403, resp2.getStatus());
        assertEquals(40300, bodyCode(resp2));

        Shop shop = new Shop();
        shop.id = 20L;
        org.mockito.Mockito.doReturn(shop).when(shopService).requireActiveByOwner(1L);
        MockHttpServletRequest req3 = request("GET", "/api/merchant/orders");
        req3.addHeader(JwtConstants.HEADER, "Bearer tok");
        assertTrue(call(req3, new MockHttpServletResponse()));
    }

    @Test
    void rejectsSuspiciousPathVariantsBeforeRoleMatching() throws Exception {
        authenticate("tok", "ACTIVE", "BUYER", "MERCHANT");
        String[] paths = {
                "/api/admin;x/shops", "/api/admin;x/categories", "/api/admin%3Bx/shops",
                "/api/admin//shops", "/api/admin/./shops", "/api/admin/../admin/shops",
                "/api/merchant;x/orders", "/api/admin/shops;x",
                "/api/admin\\shops", "/api/admin\u0000/shops", "/api/admin\r/shops", "/api/admin\n/shops"
        };
        for (String p : paths) {
            MockHttpServletRequest req = request("GET", p);
            req.addHeader(JwtConstants.HEADER, "Bearer tok");
            MockHttpServletResponse resp = new MockHttpServletResponse();
            assertTrue(!call(req, resp), p);
            assertEquals(403, resp.getStatus(), p);
            assertEquals(40300, bodyCode(resp), p);
        }
        verify(shopService, never()).requireActiveByOwner(anyLong());

        MockHttpServletResponse anonymous = new MockHttpServletResponse();
        assertTrue(!call(request("GET", "/api/admin;x/shops"), anonymous));
        assertEquals(403, anonymous.getStatus());
        assertEquals(40300, bodyCode(anonymous));

        // 正常后台路径仍按角色矩阵工作
        authenticate("tok", "ACTIVE", "PLATFORM_ADMIN");
        MockHttpServletRequest adminReq = request("GET", "/api/admin/shops");
        adminReq.addHeader(JwtConstants.HEADER, "Bearer tok");
        assertTrue(call(adminReq, new MockHttpServletResponse()));
    }

    @Test
    void merchantEntryPathsAllowBuyers() throws Exception {
        authenticate("tok", "ACTIVE", "BUYER");
        String[][] entries = {
                {"POST", "/api/merchant/shops"},
                {"GET", "/api/merchant/shops/mine"},
                {"PUT", "/api/merchant/shops/mine"}
        };
        for (String[] e : entries) {
            MockHttpServletRequest req = request(e[0], e[1]);
            req.addHeader(JwtConstants.HEADER, "Bearer tok");
            assertTrue(call(req, new MockHttpServletResponse()), e[0] + " " + e[1]);
        }
        verify(shopService, never()).requireActiveByOwner(anyLong());
    }
}
