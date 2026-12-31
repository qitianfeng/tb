package com.tb.admin;

import com.tb.admin.domain.AuditLog;
import com.tb.admin.repository.AuditLogRepository;
import com.tb.admin.spi.AuditPortImpl;
import com.tb.common.contract.AuditCommand;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.security.AuthContext;
import com.tb.common.security.AuthPrincipal;
import com.tb.common.spi.TimeProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.MDC;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class AuditPortImplTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    @AfterEach
    void cleanup() {
        AuthContext.clear();
        MDC.clear();
    }

    private AuditLog capture(AuditPortImpl port, AuditLogRepository repo) {
        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(repo).save(captor.capture());
        return captor.getValue();
    }

    @Test
    void recordWritesAllFieldsAndTraceId() {
        AuditLogRepository repo = mock(AuditLogRepository.class);
        AuditPortImpl port = new AuditPortImpl(repo, new SnowflakeIdGenerator(1), () -> NOW);
        MDC.put("traceId", "trace-12345678");
        port.record(new AuditCommand(5L, "MERCHANT", "REFUND_AGREE", "REFUND", "R1", "APPROVED", null));
        AuditLog log = capture(port, repo);
        assertEquals(5L, log.actorId);
        assertEquals("MERCHANT", log.actorRole);
        assertEquals("REFUND_AGREE", log.action);
        assertEquals("REFUND", log.objectType);
        assertEquals("R1", log.objectId);
        assertEquals("APPROVED", log.result);
        assertEquals("{}", log.detail);
        assertEquals("trace-12345678", log.traceId);
        assertEquals(NOW, log.createdAt);
    }

    @Test
    void recordFillsActorFromAuthContextWhenMissing() {
        AuditLogRepository repo = mock(AuditLogRepository.class);
        AuditPortImpl port = new AuditPortImpl(repo, new SnowflakeIdGenerator(1), () -> NOW);
        AuthContext.set(new AuthPrincipal(9L, List.of("PLATFORM_ADMIN")));
        port.record(new AuditCommand(0L, "SYSTEM", "SHOP_AUDIT", "SHOP", "5", "APPROVED", "{\"reason\":\"\"}"));
        AuditLog log = capture(port, repo);
        assertEquals(9L, log.actorId);
        assertEquals("PLATFORM_ADMIN", log.actorRole);
        assertEquals("{\"reason\":\"\"}", log.detail);
    }

    @Test
    void recordInfersMerchantOrBuyerRoleFromPrincipal() {
        AuditLogRepository repo = mock(AuditLogRepository.class);
        AuditPortImpl port = new AuditPortImpl(repo, new SnowflakeIdGenerator(1), () -> NOW);
        AuthContext.set(new AuthPrincipal(9L, List.of("MERCHANT")));
        port.record(new AuditCommand(0L, null, "A", "B", "1", "OK", null));
        AuthContext.set(new AuthPrincipal(10L, List.of("BUYER")));
        port.record(new AuditCommand(0L, "SYSTEM", "A", "B", "1", "OK", null));
        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(repo, org.mockito.Mockito.times(2)).save(captor.capture());
        assertEquals("MERCHANT", captor.getAllValues().get(0).actorRole);
        assertEquals("BUYER", captor.getAllValues().get(1).actorRole);
    }

    @Test
    void recordDefaultsMissingRoleToSystemWithoutPrincipal() {
        AuditLogRepository repo = mock(AuditLogRepository.class);
        AuditPortImpl port = new AuditPortImpl(repo, new SnowflakeIdGenerator(1), () -> NOW);
        port.record(new AuditCommand(0L, null, "A", "B", "1", "OK", null));
        AuditLog log = capture(port, repo);
        assertEquals(0L, log.actorId);
        assertEquals("SYSTEM", log.actorRole);
    }
}
