package com.tb.common.contract;

import java.time.Instant;

public record LatePaymentCommand(
        String paymentNo,
        String orderNo,
        String notifyId,
        long amount,
        Instant paidAt) {
}
