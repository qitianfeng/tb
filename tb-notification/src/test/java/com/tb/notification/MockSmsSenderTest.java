package com.tb.notification;

import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.TimeProvider;
import com.tb.common.util.DigestUtil;
import com.tb.notification.domain.SmsSendLog;
import com.tb.notification.repository.SmsSendLogRepository;
import com.tb.notification.sms.MockSmsSender;
import com.tb.notification.sms.SmsCommand;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MockSmsSenderTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private static SmsCommand command() {
        return new SmsCommand("ORDER_SHIPPED", "O1", 7L, "138****0001", "ORDER_SHIPPED",
                Map.of("orderNo", "O1"), NOW);
    }

    @Test
    void sendPersistsSentLogWithDedupKeyAndDefaults() {
        SmsSendLogRepository repo = mock(SmsSendLogRepository.class);
        MockSmsSender sender = new MockSmsSender(repo, new SnowflakeIdGenerator(1), () -> NOW, 0);
        when(repo.existsByDedupKey(anyString())).thenReturn(false);

        sender.send(command());

        ArgumentCaptor<SmsSendLog> captor = ArgumentCaptor.forClass(SmsSendLog.class);
        verify(repo).saveAndFlush(captor.capture());
        SmsSendLog log = captor.getValue();
        assertEquals(7L, log.userId);
        assertEquals("138****0001", log.phoneMasked);
        assertEquals("ORDER_SHIPPED", log.templateCode);
        assertTrue(log.params.contains("orderNo"));
        assertEquals("SENT", log.status);
        assertEquals(1, log.attempts);
        assertEquals("O1", log.bizNo);
        assertEquals(DigestUtil.sha256Hex("ORDER_SHIPPED|O1|7"), log.dedupKey);
        assertEquals(NOW, log.createdAt);
        assertEquals(NOW, log.updatedAt);
    }

    @Test
    void sendUsesDefaultsWhenTemplateAndParamsMissing() {
        SmsSendLogRepository repo = mock(SmsSendLogRepository.class);
        MockSmsSender sender = new MockSmsSender(repo, new SnowflakeIdGenerator(1), () -> NOW, 0);
        when(repo.existsByDedupKey(anyString())).thenReturn(false);
        sender.send(new SmsCommand("EVENT", "B1", 7L, "138****0001", null, null, null));
        ArgumentCaptor<SmsSendLog> captor = ArgumentCaptor.forClass(SmsSendLog.class);
        verify(repo).saveAndFlush(captor.capture());
        assertEquals("DEFAULT", captor.getValue().templateCode);
        assertEquals("{}", captor.getValue().params);
        assertEquals(NOW, captor.getValue().createdAt);
    }

    @Test
    void retriesUntilAttemptExceedsFailTimes() {
        SmsSendLogRepository repo = mock(SmsSendLogRepository.class);
        MockSmsSender sender = new MockSmsSender(repo, new SnowflakeIdGenerator(1), () -> NOW, 2);
        when(repo.existsByDedupKey(anyString())).thenReturn(false);

        SmsCommand cmd = command();
        assertThrows(RuntimeException.class, () -> sender.send(cmd));
        assertThrows(RuntimeException.class, () -> sender.send(cmd));
        verify(repo, never()).saveAndFlush(any());
        sender.send(cmd);
        ArgumentCaptor<SmsSendLog> captor = ArgumentCaptor.forClass(SmsSendLog.class);
        verify(repo).saveAndFlush(captor.capture());
        assertEquals(3, captor.getValue().attempts);
    }

    @Test
    void skipsAlreadySentDedupKeyAndIgnoresUniqueRace() {
        SmsSendLogRepository repo = mock(SmsSendLogRepository.class);
        MockSmsSender sender = new MockSmsSender(repo, new SnowflakeIdGenerator(1), () -> NOW, 0);
        when(repo.existsByDedupKey(anyString())).thenReturn(true);
        sender.send(command());
        verify(repo, never()).saveAndFlush(any());

        when(repo.existsByDedupKey(anyString())).thenReturn(false);
        when(repo.saveAndFlush(any(SmsSendLog.class))).thenThrow(new DataIntegrityViolationException("dup"));
        sender.send(new SmsCommand("OTHER", "B2", 8L, "138****0002", null, null, NOW));
    }

    @Test
    void dedupKeyDependsOnEventBizNoAndRecipient() {
        SmsSendLogRepository repo = mock(SmsSendLogRepository.class);
        MockSmsSender sender = new MockSmsSender(repo, new SnowflakeIdGenerator(1), () -> NOW, 0);
        SmsCommand cmd = command();
        String key = sender.dedupKey(cmd);
        assertEquals(key, sender.dedupKey(cmd));
        assertEquals(DigestUtil.sha256Hex("ORDER_SHIPPED|O1|7"), key);
        assertTrue(!key.equals(DigestUtil.sha256Hex("ORDER_SHIPPED|O1|8")));
        assertTrue(!key.equals(DigestUtil.sha256Hex("OTHER|O1|7")));
    }
}
