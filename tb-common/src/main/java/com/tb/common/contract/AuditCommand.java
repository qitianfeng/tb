package com.tb.common.contract;

public record AuditCommand(
        long actorId,
        String actorRole,
        String action,
        String objectType,
        String objectId,
        String result,
        String detailJson) {
}
