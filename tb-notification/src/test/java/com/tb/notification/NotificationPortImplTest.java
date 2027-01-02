package com.tb.notification;

import com.tb.common.contract.Channel;
import com.tb.common.contract.NotifyCommand;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.TimeProvider;
import com.tb.notification.domain.Message;
import com.tb.notification.domain.SmsSendLog;
import com.tb.notification.repository.MessageRepository;
import com.tb.notification.repository.SmsSendLogRepository;
import com.tb.notification.sms.SmsCommand;
import com.tb.notification.sms.SmsSender;
import com.tb.notification.spi.NotificationPortImpl;
import com.tb.user.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationPortImplTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private MessageRepository messageRepository;
    private SmsSendLogRepository smsLogRepository;
    private SmsSender smsSender;
    private UserService userService;
    private NotificationPortImpl port;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        messageRepository = mock(MessageRepository.class);
        smsLogRepository = mock(SmsSendLogRepository.class);
        smsSender = mock(SmsSender.class);
        userService = mock(UserService.class);
        when(userService.maskedPhone(7L)).thenReturn("138****0001");
        ObjectProvider<SmsSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(smsSender);
        PlatformTransactionManager txm = mock(PlatformTransactionManager.class);
        when(txm.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        port = new NotificationPortImpl(messageRepository, smsLogRepository, provider, userService,
                new SnowflakeIdGenerator(1), () -> NOW, Runnable::run, txm);
    }

    @AfterEach
    void clearTx() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private static NotifyCommand command(List<Channel> channels, String title, String content) {
        return new NotifyCommand("ORDER_CREATED", "ORDER", "O1", 7L, "BUYER", title, content,
                channels, "ORDER_CREATED", Map.of("orderNo", "O1"), NOW);
    }

    @Test
    void inAppNotificationWritesDedupedTruncatedMessage() {
        when(messageRepository.existsByDedupKey(anyString())).thenReturn(false);
        port.notify(command(List.of(Channel.IN_APP), "t".repeat(130), "c".repeat(520)));

        ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);
        verify(messageRepository).saveAndFlush(captor.capture());
        Message m = captor.getValue();
        assertEquals(7L, m.userId);
        assertEquals("BUYER", m.role);
        assertEquals("ORDER_CREATED", m.type);
        assertEquals("ORDER", m.bizType);
        assertEquals("O1", m.bizNo);
        assertEquals(120, m.title.length());
        assertEquals(500, m.content.length());
        assertFalse(m.readFlag);
        assertEquals(NOW, m.createdAt);
        verify(smsSender, never()).send(any());
    }

    @Test
    void emptyChannelsDefaultsToInAppAndSkipsDuplicate() {
        when(messageRepository.existsByDedupKey(anyString())).thenReturn(true);
        port.notify(command(List.of(), "标题", "内容"));
        verify(messageRepository, never()).saveAndFlush(any());
        verify(messageRepository).existsByDedupKey(anyString());
        verify(smsSender, never()).send(any());
    }

    @Test
    void nullChannelsAlsoWritesMessageAndNullCommandIsIgnored() {
        when(messageRepository.existsByDedupKey(anyString())).thenReturn(false);
        port.notify(new NotifyCommand("E", "B", "1", 7L, "BUYER", "t", "c", null, null, null, null));
        verify(messageRepository).saveAndFlush(any(Message.class));

        port.notify(null);
        verify(messageRepository, org.mockito.Mockito.times(1)).saveAndFlush(any(Message.class));
    }

    @Test
    void smsChannelSendsSmsWithMaskedPhoneAndSkipsWhenDeduped() {
        when(smsLogRepository.existsByDedupKey(anyString())).thenReturn(false);
        port.notify(command(List.of(Channel.SMS), "标题", "内容"));

        ArgumentCaptor<SmsCommand> captor = ArgumentCaptor.forClass(SmsCommand.class);
        verify(smsSender).send(captor.capture());
        SmsCommand sms = captor.getValue();
        assertEquals("ORDER_CREATED", sms.eventType());
        assertEquals("O1", sms.bizNo());
        assertEquals(7L, sms.recipientUserId());
        assertEquals("138****0001", sms.phoneMasked());
        assertEquals("ORDER_CREATED", sms.templateCode());
        assertEquals(Map.of("orderNo", "O1"), sms.params());
        verify(messageRepository, never()).saveAndFlush(any());

        when(smsLogRepository.existsByDedupKey(anyString())).thenReturn(true);
        port.notify(command(List.of(Channel.SMS), "标题", "内容"));
        verify(smsSender, org.mockito.Mockito.times(1)).send(any());
    }

    @Test
    void smsRetriesOnceThenSucceeds() {
        when(smsLogRepository.existsByDedupKey(anyString())).thenReturn(false);
        AtomicInteger calls = new AtomicInteger();
        org.mockito.Mockito.doAnswer(inv -> {
            if (calls.incrementAndGet() == 1) throw new RuntimeException("temporary");
            return null;
        }).when(smsSender).send(any(SmsCommand.class));

        port.notify(command(List.of(Channel.SMS), "标题", "内容"));
        assertEquals(2, calls.get());
        verify(smsLogRepository, never()).saveAndFlush(any());
    }

    @Test
    void smsFailureAfterRetriesWritesFailedLog() {
        when(smsLogRepository.existsByDedupKey(anyString())).thenReturn(false);
        doThrow(new RuntimeException("down")).when(smsSender).send(any(SmsCommand.class));
        Thread.currentThread().interrupt();
        try {
            port.notify(command(List.of(Channel.SMS), "标题", "内容"));
        } finally {
            Thread.interrupted();
        }
        ArgumentCaptor<SmsSendLog> captor = ArgumentCaptor.forClass(SmsSendLog.class);
        verify(smsLogRepository).saveAndFlush(captor.capture());
        SmsSendLog log = captor.getValue();
        assertEquals("FAILED", log.status);
        assertEquals(4, log.attempts);
        assertEquals("down", log.lastError);
        assertEquals("138****0001", log.phoneMasked);
    }

    @Test
    void smsWithoutSenderIsSkipped() {
        @SuppressWarnings("unchecked")
        ObjectProvider<SmsSender> none = mock(ObjectProvider.class);
        when(none.getIfAvailable()).thenReturn(null);
        PlatformTransactionManager txm = mock(PlatformTransactionManager.class);
        when(txm.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        NotificationPortImpl isolated = new NotificationPortImpl(messageRepository, smsLogRepository, none,
                userService, new SnowflakeIdGenerator(1), () -> NOW, Runnable::run, txm);
        when(smsLogRepository.existsByDedupKey(anyString())).thenReturn(false);
        isolated.notify(command(List.of(Channel.SMS), "t", "c"));
        verify(smsSender, never()).send(any());
        verify(smsLogRepository, never()).saveAndFlush(any());
    }

    @Test
    void afterCommitDefersDispatchUntilTransactionCommits() {
        when(messageRepository.existsByDedupKey(anyString())).thenReturn(false);
        TransactionSynchronizationManager.initSynchronization();
        port.notify(command(List.of(Channel.IN_APP), "t", "c"));
        verify(messageRepository, never()).saveAndFlush(any());
        List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
        assertEquals(1, syncs.size());
        syncs.get(0).afterCommit();
        verify(messageRepository).saveAndFlush(any(Message.class));
    }

    @Test
    void rejectedExecutorDoesNotThrow() {
        PlatformTransactionManager txm = mock(PlatformTransactionManager.class);
        when(txm.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        NotificationPortImpl isolated = new NotificationPortImpl(messageRepository, smsLogRepository,
                providerReturning(smsSender), userService, new SnowflakeIdGenerator(1), () -> NOW,
                task -> { throw new RejectedExecutionException("full"); }, txm);
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(
                () -> isolated.notify(command(List.of(Channel.IN_APP), "t", "c")));
    }

    @SuppressWarnings("unchecked")
    private static ObjectProvider<SmsSender> providerReturning(SmsSender sender) {
        ObjectProvider<SmsSender> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(sender);
        return p;
    }
}
