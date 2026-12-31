package com.tb.refund.job;

import com.tb.common.spi.TimeProvider;
import com.tb.refund.domain.Refund;
import com.tb.refund.repository.RefundRepository;
import com.tb.refund.service.RefundService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

@Component
public class RefundArbitrationJob {
    private static final Logger log = LoggerFactory.getLogger(RefundArbitrationJob.class);
    private static final String LOCK_KEY = "job:lock:RefundArbitrationJob";
    private final RefundRepository refundRepository;
    private final RefundService refundService;
    private final TimeProvider timeProvider;
    private final ObjectProvider<StringRedisTemplate> redis;
    private final int batchSize;

    public RefundArbitrationJob(RefundRepository refundRepository, RefundService refundService,
                                TimeProvider timeProvider, ObjectProvider<StringRedisTemplate> redis,
                                @Value("${tb.refund.arbitration-batch:200}") int batchSize) {
        this.refundRepository = refundRepository;
        this.refundService = refundService;
        this.timeProvider = timeProvider;
        this.redis = redis;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${tb.refund.arbitration-interval:PT60S}")
    public void run() {
        StringRedisTemplate rt = redis.getIfAvailable();
        String token = UUID.randomUUID().toString();
        boolean locked = false;
        if (rt != null) {
            try {
                Boolean ok = rt.opsForValue().setIfAbsent(LOCK_KEY, token, Duration.ofSeconds(120));
                locked = Boolean.TRUE.equals(ok);
                if (!locked) return;
            } catch (Exception e) {
                log.warn("redis unavailable, run refund arbitration without lock: {}", e.getMessage());
            }
        }
        try {
            List<Refund> list = refundRepository.findByStatusAndDeadlineLessThanEqual(
                    "PENDING_MERCHANT", timeProvider.now(), PageRequest.of(0, batchSize));
            for (Refund r : list) {
                try {
                    refundService.transferOne(r.refundNo);
                } catch (Exception e) {
                    log.error("refund arbitration transfer failed refundNo={}", r.refundNo, e);
                }
            }
        } finally {
            if (rt != null && locked) {
                try {
                    if (token.equals(rt.opsForValue().get(LOCK_KEY))) rt.delete(LOCK_KEY);
                } catch (Exception ignored) { }
            }
        }
    }
}
