package com.tb.app.security;

import com.tb.common.security.AuthContext;
import com.tb.common.security.AuthPrincipal;
import com.tb.common.web.ForbiddenException;
import com.tb.common.web.UnauthorizedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * 后台接口的纵深防御：按 Spring MVC 实际匹配到的路由模式再次校验 PLATFORM_ADMIN，
 * 避免过滤器路径匹配遗漏（例如容器/MVC 对路径规范化结果不一致）时直接放行后台能力。
 */
public class AdminRoleInterceptor implements HandlerInterceptor {
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) return true;
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (pattern == null) return true;
        String path = pattern.toString();
        if (!(path.equals("/api/admin") || path.startsWith("/api/admin/"))) return true;
        AuthPrincipal principal = AuthContext.current();
        if (principal == null) throw new UnauthorizedException("未登录");
        if (!principal.hasRole("PLATFORM_ADMIN")) throw new ForbiddenException("角色无权访问");
        return true;
    }
}
