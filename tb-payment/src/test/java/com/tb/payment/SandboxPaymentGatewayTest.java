package com.tb.payment;

import com.tb.common.web.ForbiddenException;
import com.tb.payment.gateway.SandboxPaymentGateway;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class SandboxPaymentGatewayTest {
    private final SandboxPaymentGateway gateway = new SandboxPaymentGateway("test-callback-secret");

    @Test
    void signAndVerify() {
        String ts = Long.toString(Instant.now().getEpochSecond());
        String sig = gateway.sign("P1", 6797L, "N1", ts);
        assertDoesNotThrow(() -> gateway.verify("P1", 6797L, "N1", ts, sig));
        assertThrows(ForbiddenException.class, () -> gateway.verify("P1", 6798L, "N1", ts, sig));
        assertThrows(ForbiddenException.class, () -> gateway.verify("P1", 6797L, "N1", ts, "bad"));
        assertThrows(ForbiddenException.class, () -> gateway.verify("P1", 6797L, "N1", null, sig));
    }

    @Test
    void rejectsExpiredTimestamp() {
        String ts = Long.toString(Instant.now().getEpochSecond() - 1000);
        String sig = gateway.sign("P1", 1L, "N1", ts);
        assertThrows(ForbiddenException.class, () -> gateway.verify("P1", 1L, "N1", ts, sig));
    }
}
