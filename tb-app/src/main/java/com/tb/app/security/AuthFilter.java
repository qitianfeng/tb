package com.tb.app.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tb.common.security.AuthContext;
import com.tb.common.security.AuthPrincipal;
import com.tb.common.security.JwtConstants;
import com.tb.common.web.ApiResponse;
import com.tb.common.web.UnauthorizedException;
import com.tb.shop.service.ShopService;
import com.tb.user.domain.User;
import com.tb.user.service.JwtService;
import com.tb.user.service.UserService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class AuthFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(AuthFilter.class);
    private final JwtService jwtService;
    private final UserService userService;
    private final ShopService shopService;
    private final ObjectMapper objectMapper;

    public AuthFilter(JwtService jwtService, UserService userService, ShopService shopService, ObjectMapper objectMapper) {
        this.jwtService = jwtService;
        this.userService = userService;
        this.shopService = shopService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String method = request.getMethod();
        String path = resolvePath(request);
        if (path == null) {
            deny(response, request.getRequestURI(), "非法请求路径");
            return;
        }
        if ("OPTIONS".equalsIgnoreCase(method)) {
            chain.doFilter(request, response);
            return;
        }
        try {
            if (isPublic(method, path)) {
                chain.doFilter(request, response);
                return;
            }
            if (!path.startsWith("/api/")) {
                chain.doFilter(request, response);
                return;
            }
            AuthPrincipal principal = authenticate(request);
            if (principal == null) {
                write(response, 401, 40100, "未登录或登录已失效");
                return;
            }
            AuthContext.set(principal);
            request.setAttribute(JwtConstants.ATTR_PRINCIPAL, principal);
            if (path.startsWith("/api/admin/")) {
                if (!principal.hasRole("PLATFORM_ADMIN")) {
                    deny(response, path, "角色无权访问");
                    return;
                }
            } else if (path.startsWith("/api/merchant/")) {
                if (!isMerchantEntry(method, path)) {
                    if (!principal.hasRole("MERCHANT")) {
                        deny(response, path, "角色无权访问");
                        return;
                    }
                    try {
                        shopService.requireActiveByOwner(principal.userId());
                    } catch (RuntimeException e) {
                        deny(response, path, "店铺未开通");
                        return;
                    }
                }
            }
            chain.doFilter(request, response);
        } finally {
            AuthContext.clear();
        }
    }

    /**
     * 使用规范化后的请求路径做鉴权匹配。Servlet 容器/Spring MVC 会剥离路径段中的矩阵参数，
     * 若直接用原始 requestURI 做前缀匹配，/api/admin;x/... 会绕过角色校验。
     * 这里统一拒绝分号、编码、反斜杠、重复斜杠与点段等可能改变 MVC 路由结果的形态。
     */
    private String resolvePath(HttpServletRequest request) {
        String raw = request.getRequestURI();
        if (raw == null || raw.isEmpty()) return "/";
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && raw.startsWith(contextPath)) {
            raw = raw.substring(contextPath.length());
            if (raw.isEmpty()) raw = "/";
        }
        if (!raw.startsWith("/")) return null;
        if (raw.indexOf(';') >= 0 || raw.indexOf('%') >= 0 || raw.indexOf('\\') >= 0
                || raw.indexOf('\0') >= 0 || raw.indexOf('\r') >= 0 || raw.indexOf('\n') >= 0) {
            return null;
        }
        if (raw.contains("//")) return null;
        for (String segment : raw.split("/", -1)) {
            if (".".equals(segment) || "..".equals(segment)) return null;
        }
        return raw;
    }

    private AuthPrincipal authenticate(HttpServletRequest request) {
        String header = request.getHeader(JwtConstants.HEADER);
        if (header == null || !header.startsWith(JwtConstants.PREFIX)) return null;
        String token = header.substring(JwtConstants.PREFIX.length()).trim();
        try {
            JwtService.Payload payload = jwtService.parse(token);
            User user = userService.requireUser(payload.userId());
            if (!"ACTIVE".equals(user.status)) return null;
            List<String> roles = userService.roles(payload.userId());
            return new AuthPrincipal(payload.userId(), roles);
        } catch (UnauthorizedException e) {
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isPublic(String method, String path) {
        if ("POST".equals(method) && ("/api/auth/register".equals(path) || "/api/auth/login".equals(path))) return true;
        if ("GET".equals(method) && "/api/categories/tree".equals(path)) return true;
        if ("GET".equals(method) && (path.equals("/api/products") || path.startsWith("/api/products/"))) return true;
        if ("POST".equals(method) && "/api/payments/notify".equals(path)) return true;
        if ("GET".equals(method) && (path.equals("/actuator/health") || path.startsWith("/actuator/health/"))) return true;
        if (path.startsWith("/api/_demo/")) return true;
        if (path.startsWith("/error")) return true;
        return false;
    }

    private boolean isMerchantEntry(String method, String path) {
        if ("POST".equals(method) && "/api/merchant/shops".equals(path)) return true;
        if ("GET".equals(method) && "/api/merchant/shops/mine".equals(path)) return true;
        if ("PUT".equals(method) && "/api/merchant/shops/mine".equals(path)) return true;
        return false;
    }

    private void deny(HttpServletResponse response, String path, String message) throws IOException {
        log.warn("event=ACCESS_DENIED path={} result=DENIED", path);
        write(response, 403, 40300, message);
    }

    private void write(HttpServletResponse response, int httpStatus, int code, String message) throws IOException {
        response.setStatus(httpStatus);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(ApiResponse.fail(code, message)));
    }
}
