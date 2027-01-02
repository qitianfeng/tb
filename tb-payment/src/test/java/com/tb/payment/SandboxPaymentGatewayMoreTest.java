package com.tb.payment;

import com.tb.common.web.ForbiddenException;
import com.tb.payment.gateway.SandboxPaymentGateway;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SandboxPaymentGatewayMoreTest {
    @Test
    void requiresNonBlankSecret() {
        assertThrows(IllegalStateException.class, () -> new SandboxPaymentGateway(null));
        assertThrows(IllegalStateException.class, () -> new SandboxPaymentGateway(" "));
    }

    @Test
    void acceptsUppercaseSignatureAndRejectsMalformedTimestamp() {
        SandboxPaymentGateway gateway = new SandboxPaymentGateway("secret");
        String ts = Long.toString(Instant.now().getEpochSecond());
        String sig = gateway.sign("P1", 100L, "N1", ts);
        assertDoesNotThrow(() -> gateway.verify("P1", 100L, "N1", " " + ts + " ", sig.toUpperCase()));
        assertThrows(ForbiddenException.class, () -> gateway.verify("P1", 100L, "N1", "abc", sig));
        assertThrows(ForbiddenException.class, () -> gateway.verify(null, 100L, "N1", ts, sig));
        assertThrows(ForbiddenException.class, () -> gateway.verify("P1", 100L, null, ts, sig));
        assertThrows(ForbiddenException.class, () -> gateway.verify("P1", 100L, "N1", ts, null));
    }

    @Test
    void rejectsTimestampOutsideWindowIncludingLongExtremes() {
        SandboxPaymentGateway gateway = new SandboxPaymentGateway("secret");
        for (String ts : new String[]{Long.toString(Long.MIN_VALUE), Long.toString(Long.MAX_VALUE),
                Long.toString(Instant.now().getEpochSecond() - 301),
                Long.toString(Instant.now().getEpochSecond() + 301)}) {
            String sig = gateway.sign("P1", 100L, "N1", ts);
            assertThrows(ForbiddenException.class, () -> gateway.verify("P1", 100L, "N1", ts, sig), ts);
        }
    }

    @Test
    void refundIsNoOp() {
        SandboxPaymentGateway gateway = new SandboxPaymentGateway("secret");
        assertDoesNotThrow(() -> gateway.refund("P1", "R1", 100L));
    }
}
