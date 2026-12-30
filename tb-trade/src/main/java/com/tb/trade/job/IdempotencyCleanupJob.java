package com.tb.trade.job;

import com.tb.common.spi.TimeProvider;
import com.tb.trade.repository.IdempotencyRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;

@Component
public class IdempotencyCleanupJob {
    private final IdempotencyRepository idempotencyRepository;
    private final TimeProvider timeProvider;

    public IdempotencyCleanupJob(IdempotencyRepository idempotencyRepository, TimeProvider timeProvider) {
        this.idempotencyRepository = idempotencyRepository;
        this.timeProvider = timeProvider;
    }

    @Scheduled(cron = "0 0 3 * * *")
    @Transactional
    public void run() {
        idempotencyRepository.deleteExpired(timeProvider.now().minus(Duration.ofDays(1)));
    }
}
