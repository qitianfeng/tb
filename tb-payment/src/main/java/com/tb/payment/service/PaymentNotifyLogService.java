package com.tb.payment.service;

import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.TimeProvider;
import com.tb.payment.domain.PaymentNotifyLog;
import com.tb.payment.repository.PaymentNotifyLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class PaymentNotifyLogService {
    private final PaymentNotifyLogRepository repository;
    private final SnowflakeIdGenerator idGenerator;
    private final TimeProvider timeProvider;

    public PaymentNotifyLogService(PaymentNotifyLogRepository repository, SnowflakeIdGenerator idGenerator,
                                   TimeProvider timeProvider) {
        this.repository = repository;
        this.idGenerator = idGenerator;
        this.timeProvider = timeProvider;
    }

    @Transactional
    public void upsert(String notifyId, String paymentNo, long amount, String verifyResult,
                       String processResult, String lastError) {
        Instant now = timeProvider.now();
        PaymentNotifyLog log = repository.findByNotifyId(notifyId).orElse(null);
        if (log == null) {
            log = new PaymentNotifyLog();
            log.id = idGenerator.nextId();
            log.notifyId = notifyId;
            log.paymentNo = paymentNo;
            log.amount = amount;
            log.verifyResult = verifyResult;
            log.processResult = processResult;
            log.attempts = 1;
            log.lastError = lastError;
            log.createdAt = now;
            log.updatedAt = now;
        } else {
            if ("OK".equals(log.processResult) && !"OK".equals(processResult)) {
                return;
            }
            log.paymentNo = paymentNo;
            log.amount = amount;
            log.verifyResult = verifyResult;
            log.processResult = processResult;
            log.attempts = (log.attempts == null ? 0 : log.attempts) + 1;
            log.lastError = lastError;
            log.updatedAt = now;
        }
        repository.saveAndFlush(log);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(String notifyId, String paymentNo, long amount, String verifyResult, String lastError) {
        upsert(notifyId, paymentNo, amount, verifyResult, "FAILED", lastError);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordSkipped(String notifyId, String paymentNo, long amount, String lastError) {
        upsert(notifyId, paymentNo, amount, "OK", "SKIPPED", lastError);
    }

    public boolean isProcessedOk(String notifyId) {
        return repository.findByNotifyId(notifyId).map(l -> "OK".equals(l.processResult)).orElse(false);
    }
}
