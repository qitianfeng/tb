package com.tb.common.contract;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record NotifyCommand(
        String eventType,
        String bizType,
        String bizNo,
        long recipientUserId,
        String recipientRole,
        String title,
        String content,
        List<Channel> channels,
        String smsTemplateCode,
        Map<String, String> smsParams,
        Instant occurredAt) {
}
