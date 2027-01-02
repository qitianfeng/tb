package com.tb.payment;

import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.TimeProvider;
import com.tb.payment.domain.PaymentNotifyLog;
import com.tb.payment.repository.PaymentNotifyLogRepository;
import com.tb.payment.service.PaymentNotifyLogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentNotifyLogServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private PaymentNotifyLogRepository repository;
    private PaymentNotifyLogService service;

    @BeforeEach
    void setUp() {
        repository = mock(PaymentNotifyLogRepository.class);
        service = new PaymentNotifyLogService(repository, new SnowflakeIdGenerator(1), () -> NOW);
    }

    @Test
    void upsertCreatesNewLogWithAttemptsOne() {
        when(repository.findByNotifyId("N1")).thenReturn(Optional.empty());
        service.upsert("N1", "P1", 6797L, "OK", "OK", null);
        ArgumentCaptor<PaymentNotifyLog> captor = ArgumentCaptor.forClass(PaymentNotifyLog.class);
        verify(repository).saveAndFlush(captor.capture());
        PaymentNotifyLog l = captor.getValue();
        assertEquals("N1", l.notifyId);
        assertEquals("P1", l.paymentNo);
        assertEquals(6797L, l.amount);
        assertEquals("OK", l.verifyResult);
        assertEquals("OK", l.processResult);
        assertEquals(1, l.attempts);
        assertEquals(NOW, l.createdAt);
        assertEquals(NOW, l.updatedAt);
    }

    @Test
    void upsertUpdatesExistingFailedLogAndIncrementsAttempts() {
        PaymentNotifyLog existing = new PaymentNotifyLog();
        existing.id = 5L;
        existing.notifyId = "N1";
        existing.processResult = "FAILED";
        existing.attempts = 2;
        when(repository.findByNotifyId("N1")).thenReturn(Optional.of(existing));

        service.upsert("N1", "P1", 6797L, "OK", "OK", null);
        assertEquals("OK", existing.processResult);
        assertEquals(3, existing.attempts);
        assertEquals(NOW, existing.updatedAt);
        verify(repository).saveAndFlush(existing);
    }

    @Test
    void upsertTreatsNullAttemptsAsZero() {
        PaymentNotifyLog existing = new PaymentNotifyLog();
        existing.notifyId = "N1";
        existing.processResult = "FAILED";
        existing.attempts = null;
        when(repository.findByNotifyId("N1")).thenReturn(Optional.of(existing));
        service.upsert("N1", "P1", 100L, "OK", "SKIPPED", "err");
        assertEquals(1, existing.attempts);
        assertEquals("SKIPPED", existing.processResult);
        assertEquals("err", existing.lastError);
    }

    @Test
    void upsertDoesNotDowngradeProcessedOkRecord() {
        PaymentNotifyLog existing = new PaymentNotifyLog();
        existing.notifyId = "N1";
        existing.processResult = "OK";
        existing.attempts = 1;
        when(repository.findByNotifyId("N1")).thenReturn(Optional.of(existing));
        service.upsert("N1", "P1", 100L, "BAD_SIGN", "FAILED", "late");
        verify(repository, never()).saveAndFlush(any());
        assertEquals("OK", existing.processResult);
        assertEquals(1, existing.attempts);
    }

    @Test
    void recordFailureAndSkippedSetExpectedResults() {
        when(repository.findByNotifyId("N1")).thenReturn(Optional.empty());
        service.recordFailure("N1", "P1", 100L, "BAD_SIGN", "bad");
        ArgumentCaptor<PaymentNotifyLog> captor = ArgumentCaptor.forClass(PaymentNotifyLog.class);
        verify(repository).saveAndFlush(captor.capture());
        assertEquals("BAD_SIGN", captor.getValue().verifyResult);
        assertEquals("FAILED", captor.getValue().processResult);
        assertEquals("bad", captor.getValue().lastError);

        when(repository.findByNotifyId("N2")).thenReturn(Optional.empty());
        service.recordSkipped("N2", "P1", 100L, "skip");
        ArgumentCaptor<PaymentNotifyLog> captor2 = ArgumentCaptor.forClass(PaymentNotifyLog.class);
        verify(repository, org.mockito.Mockito.times(2)).saveAndFlush(captor2.capture());
        PaymentNotifyLog skipped = captor2.getAllValues().get(1);
        assertEquals("OK", skipped.verifyResult);
        assertEquals("SKIPPED", skipped.processResult);
    }

    @Test
    void isProcessedOkOnlyTrueForOkRecord() {
        PaymentNotifyLog ok = new PaymentNotifyLog();
        ok.processResult = "OK";
        when(repository.findByNotifyId("N1")).thenReturn(Optional.of(ok));
        when(repository.findByNotifyId("N2")).thenReturn(Optional.empty());
        PaymentNotifyLog failed = new PaymentNotifyLog();
        failed.processResult = "FAILED";
        when(repository.findByNotifyId("N3")).thenReturn(Optional.of(failed));

        assertTrue(service.isProcessedOk("N1"));
        assertFalse(service.isProcessedOk("N2"));
        assertFalse(service.isProcessedOk("N3"));
    }
}
