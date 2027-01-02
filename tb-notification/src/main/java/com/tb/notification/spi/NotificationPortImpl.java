package com.tb.notification.spi;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tb.common.contract.Channel;
import com.tb.common.contract.NotifyCommand;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.NotificationPort;
import com.tb.common.spi.TimeProvider;
import com.tb.common.util.DigestUtil;
import com.tb.notification.domain.Message;
import com.tb.notification.domain.SmsSendLog;
import com.tb.notification.repository.MessageRepository;
import com.tb.notification.repository.SmsSendLogRepository;
import com.tb.notification.sms.SmsCommand;
import com.tb.notification.sms.SmsSender;
import com.tb.user.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

@Component
public class NotificationPortImpl implements NotificationPort {
    private static final Logger log = LoggerFactory.getLogger(NotificationPortImpl.class);
    private final MessageRepository messageRepository;
    private final SmsSendLogRepository smsLogRepository;
    private final ObjectProvider<SmsSender> smsSender;
    private final UserService userService;
    private final SnowflakeIdGenerator idGenerator;
    private final TimeProvider timeProvider;
    private final Executor executor;
    private final TransactionTemplate requiresNew;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public NotificationPortImpl(MessageRepository messageRepository, SmsSendLogRepository smsLogRepository,
                                ObjectProvider<SmsSender> smsSender, UserService userService,
                                SnowflakeIdGenerator idGenerator, TimeProvider timeProvider,
                                @Qualifier("notificationExecutor") Executor executor,
                                PlatformTransactionManager transactionManager) {
        this.messageRepository = messageRepository;
        this.smsLogRepository = smsLogRepository;
        this.smsSender = smsSender;
        this.userService = userService;
        this.idGenerator = idGenerator;
        this.timeProvider = timeProvider;
        this.executor = executor;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public void notify(NotifyCommand command) {
        if (command == null) return;
        String traceId = MDC.get("traceId");
        Runnable task = () -> {
            if (traceId != null) MDC.put("traceId", traceId);
            try {
                dispatch(command);
            } finally {
                MDC.remove("traceId");
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    submit(task);
                }
            });
        } else {
            submit(task);
        }
    }

    private void submit(Runnable task) {
        try {
            executor.execute(task);
        } catch (RejectedExecutionException e) {
            log.error("notification queue rejected eventType={}", "unknown");
        } catch (Exception e) {
            log.error("notification submit failed", e);
        }
    }

    private void dispatch(NotifyCommand command) {
        if (command.channels() == null || command.channels().isEmpty()
                || command.channels().contains(Channel.IN_APP)) {
            writeMessageWithRetry(command);
        }
        if (command.channels() != null && command.channels().contains(Channel.SMS)) {
            sendSms(command);
        }
    }

    private void writeMessageWithRetry(NotifyCommand command) {
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                requiresNew.executeWithoutResult(status -> writeMessage(command));
                return;
            } catch (Exception e) {
                log.error("notification write failed attempt={} eventType={} bizNo={}",
                        attempt, command.eventType(), command.bizNo(), e);
                if (attempt < 3) {
                    try { Thread.sleep(attempt == 1 ? 100 : 500); } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }
    }

    private void writeMessage(NotifyCommand command) {
        String dedupKey = DigestUtil.sha256Hex(command.eventType() + "|" + command.bizNo() + "|" + command.recipientUserId());
        if (messageRepository.existsByDedupKey(dedupKey)) return;
        Message m = new Message();
        m.id = idGenerator.nextId();
        m.userId = command.recipientUserId();
        m.role = command.recipientRole();
        m.type = command.eventType();
        m.title = truncate(command.title(), 120);
        m.content = truncate(command.content(), 500);
        m.bizType = command.bizType();
        m.bizNo = command.bizNo();
        m.dedupKey = dedupKey;
        m.readFlag = false;
        m.createdAt = command.occurredAt() == null ? timeProvider.now() : command.occurredAt();
        try {
            messageRepository.saveAndFlush(m);
        } catch (DataIntegrityViolationException ignored) { }
    }

    private void sendSms(NotifyCommand command) {
        String dedupKey = DigestUtil.sha256Hex(command.eventType() + "|" + command.bizNo() + "|" + command.recipientUserId());
        if (smsLogRepository.existsByDedupKey(dedupKey)) return;
        SmsSender sender = smsSender.getIfAvailable();
        if (sender == null) return;
        String masked = userService.maskedPhone(command.recipientUserId());
        SmsCommand sms = new SmsCommand(command.eventType(), command.bizNo(), command.recipientUserId(), masked,
                command.smsTemplateCode(), command.smsParams(), command.occurredAt());
        String lastError = null;
        for (int attempt = 1; attempt <= 4; attempt++) {
            try {
                sender.send(sms);
                return;
            } catch (Exception e) {
                lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                if (attempt < 4) {
                    long sleep = (long) Math.pow(2, attempt - 1) * 1000L;
                    try { Thread.sleep(sleep); } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }
        final String finalLastError = lastError;
        try {
            requiresNew.executeWithoutResult(status -> {
                if (smsLogRepository.existsByDedupKey(dedupKey)) return;
                Instant now = timeProvider.now();
                SmsSendLog logRow = new SmsSendLog();
                logRow.id = idGenerator.nextId();
                logRow.userId = command.recipientUserId();
                logRow.phoneMasked = masked;
                logRow.templateCode = command.smsTemplateCode() == null ? "DEFAULT" : command.smsTemplateCode();
                try {
                    logRow.params = objectMapper.writeValueAsString(command.smsParams() == null ? Map.of() : command.smsParams());
                } catch (Exception e) {
                    logRow.params = "{}";
                }
                logRow.status = "FAILED";
                logRow.attempts = 4;
                logRow.lastError = truncate(finalLastError, 200);
                logRow.dedupKey = dedupKey;
                logRow.bizNo = command.bizNo();
                logRow.createdAt = now;
                logRow.updatedAt = now;
                try {
                    smsLogRepository.saveAndFlush(logRow);
                } catch (DataIntegrityViolationException ignored) { }
            });
        } catch (Exception e) {
            log.error("sms failure log write failed", e);
        }
    }

    private String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }
}
