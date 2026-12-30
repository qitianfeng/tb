package com.tb.notification.sms;

import java.time.Instant;
import java.util.Map;

public record SmsCommand(
        String eventType,
        String bizNo,
        long recipientUserId,
        String phoneMasked,
        String templateCode,
        Map<String, String> params,
        Instant occurredAt) {
}
