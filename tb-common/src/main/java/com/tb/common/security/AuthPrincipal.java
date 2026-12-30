package com.tb.common.security;

import java.util.List;

public record AuthPrincipal(long userId, List<String> roles) {
    public boolean hasRole(String role) {
        return roles != null && roles.contains(role);
    }
}
