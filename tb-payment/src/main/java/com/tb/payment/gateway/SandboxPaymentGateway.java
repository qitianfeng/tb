package com.tb.payment.gateway;

import com.tb.common.util.DigestUtil;
import com.tb.common.web.ForbiddenException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;

@Component
public class SandboxPaymentGateway implements PaymentGateway {
    private final String secret;

    public SandboxPaymentGateway(@Value("${tb.payment.callback-secret:}") String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("TB_PAYMENT_CALLBACK_SECRET is missing");
        }
        this.secret = secret;
    }

    @Override
    public String sign(String paymentNo, long amount, String notifyId, String timestamp) {
        return DigestUtil.hmacSha256Hex(secret, paymentNo + "|" + amount + "|" + notifyId + "|" + timestamp);
    }

    @Override
    public void verify(String paymentNo, long amount, String notifyId, String timestamp, String signature) {
        if (signature == null || timestamp == null || paymentNo == null || notifyId == null) {
            throw new ForbiddenException("回调验签失败");
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp.trim());
        } catch (Exception e) {
            throw new ForbiddenException("回调验签失败");
        }
        long now = Instant.now().getEpochSecond();
        if (ts < now - 300 || ts > now + 300) {
            throw new ForbiddenException("回调验签失败");
        }
        String expected = sign(paymentNo, amount, notifyId, timestamp.trim());
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), signature.trim().toLowerCase().getBytes(StandardCharsets.UTF_8))) {
            throw new ForbiddenException("回调验签失败");
        }
    }

    @Override
    public void refund(String paymentNo, String refundNo, long amount) {
        // 沙箱退款：无真实资金流
    }
}
