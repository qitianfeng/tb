package com.tb.trade.job;

import com.tb.common.spi.TimeProvider;
import com.tb.trade.domain.Order;
import com.tb.trade.repository.OrderRepository;
import com.tb.trade.service.ConfirmService;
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
public class AutoConfirmJob {
    private static final Logger log = LoggerFactory.getLogger(AutoConfirmJob.class);
    private static final String LOCK_KEY = "job:lock:AutoConfirmJob";
    private final OrderRepository orderRepository;
    private final ConfirmService confirmService;
    private final TimeProvider timeProvider;
    private final ObjectProvider<StringRedisTemplate> redis;
    private final Duration autoConfirmDays;
    private final int batchSize;

    public AutoConfirmJob(OrderRepository orderRepository, ConfirmService confirmService, TimeProvider timeProvider,
                          ObjectProvider<StringRedisTemplate> redis,
                          @Value("${tb.trade.auto-confirm-days:10d}") Duration autoConfirmDays,
                          @Value("${tb.trade.auto-confirm-batch:200}") int batchSize) {
        this.orderRepository = orderRepository;
        this.confirmService = confirmService;
        this.timeProvider = timeProvider;
        this.redis = redis;
        this.autoConfirmDays = autoConfirmDays;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${tb.trade.auto-confirm-interval:PT60S}")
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
                log.warn("redis unavailable, run auto confirm without lock: {}", e.getMessage());
            }
        }
        try {
            List<Order> list = orderRepository.findByStatusAndShippedAtLessThanEqual(
                    "SHIPPED", timeProvider.now().minus(autoConfirmDays), PageRequest.of(0, batchSize));
            for (Order o : list) {
                try {
                    confirmService.autoConfirm(o.orderNo);
                } catch (Exception e) {
                    log.error("auto confirm failed orderNo={}", o.orderNo, e);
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
