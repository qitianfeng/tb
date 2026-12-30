package com.tb.common.security;

import com.tb.common.web.UnauthorizedException;

import java.util.List;

public final class AuthContext {
    private static final ThreadLocal<AuthPrincipal> HOLDER = new ThreadLocal<>();

    private AuthContext() {}

    public static void set(AuthPrincipal principal) { HOLDER.set(principal); }
    public static void clear() { HOLDER.remove(); }

    public static AuthPrincipal current() {
        return HOLDER.get();
    }

    public static AuthPrincipal require() {
        AuthPrincipal p = HOLDER.get();
        if (p == null) throw new UnauthorizedException("未登录");
        return p;
    }

    public static long userId() {
        return require().userId();
    }

    public static List<String> roles() {
        AuthPrincipal p = HOLDER.get();
        return p == null ? List.of() : p.roles();
    }
}
