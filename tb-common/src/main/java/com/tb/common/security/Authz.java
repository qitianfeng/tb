package com.tb.common.security;

import com.tb.common.web.ForbiddenException;

public final class Authz {
    private Authz() {}

    public static void requireOwner(long ownerUserId, long currentUserId) {
        if (ownerUserId != currentUserId) {
            throw new ForbiddenException("无权访问该资源");
        }
    }

    public static void requireShopOwner(long shopOwnerId, long currentUserId) {
        if (shopOwnerId != currentUserId) {
            throw new ForbiddenException("无权访问该店铺资源");
        }
    }

    public static void requireRole(String role) {
        if (!AuthContext.roles().contains(role)) {
            throw new ForbiddenException("角色无权访问");
        }
    }
}
