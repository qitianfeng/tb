package com.tb.notification.sms;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.TimeProvider;
import com.tb.common.util.DigestUtil;
import com.tb.notification.domain.SmsSendLog;
import com.tb.notification.repository.SmsSendLogRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class MockSmsSender implements SmsSender {
    private final SmsSendLogRepository repository;
    private final SnowflakeIdGenerator idGenerator;
    private final TimeProvider timeProvider;
    private final int failTimes;
    private final Map<String, Integer> attemptsByKey = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper = new ObjectMapper();

    public MockSmsSender(SmsSendLogRepository repository, SnowflakeIdGenerator idGenerator, TimeProvider timeProvider,
                         @Value("${tb.notification.sms.mock-fail-times:0}") int failTimes) {
        this.repository = repository;
        this.idGenerator = idGenerator;
        this.timeProvider = timeProvider;
        this.failTimes = failTimes;
    }

    @Override
    public void send(SmsCommand command) {
        String dedupKey = dedupKey(command);
        int attempt = attemptsByKey.merge(dedupKey, 1, Integer::sum);
        if (attempt <= failTimes) {
            throw new RuntimeException("mock sms failure");
        }
        if (repository.existsByDedupKey(dedupKey)) return;
        Instant now = timeProvider.now();
        SmsSendLog log = new SmsSendLog();
        log.id = idGenerator.nextId();
        log.userId = command.recipientUserId();
        log.phoneMasked = command.phoneMasked();
        log.templateCode = command.templateCode() == null ? "DEFAULT" : command.templateCode();
        try {
            log.params = objectMapper.writeValueAsString(command.params() == null ? Map.of() : command.params());
        } catch (Exception e) {
            log.params = "{}";
        }
        log.status = "SENT";
        log.attempts = attempt;
        log.dedupKey = dedupKey;
        log.bizNo = command.bizNo();
        log.createdAt = now;
        log.updatedAt = now;
        try {
            repository.saveAndFlush(log);
        } catch (DataIntegrityViolationException ignored) { }
    }

    public String dedupKey(SmsCommand command) {
        return DigestUtil.sha256Hex(command.eventType() + "|" + command.bizNo() + "|" + command.recipientUserId());
    }
}
