package com.tb.trade.job;

import com.tb.common.spi.TimeProvider;
import com.tb.trade.domain.Order;
import com.tb.trade.repository.OrderRepository;
import com.tb.trade.service.OrderTimeoutService;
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
public class OrderTimeoutCloseJob {
    private static final Logger log = LoggerFactory.getLogger(OrderTimeoutCloseJob.class);
    private static final String LOCK_KEY = "job:lock:OrderTimeoutCloseJob";
    private final OrderRepository orderRepository;
    private final OrderTimeoutService timeoutService;
    private final TimeProvider timeProvider;
    private final ObjectProvider<StringRedisTemplate> redis;
    private final int batchSize;

    public OrderTimeoutCloseJob(OrderRepository orderRepository, OrderTimeoutService timeoutService,
                                TimeProvider timeProvider, ObjectProvider<StringRedisTemplate> redis,
                                @Value("${tb.trade.timeout-close-batch:200}") int batchSize) {
        this.orderRepository = orderRepository;
        this.timeoutService = timeoutService;
        this.timeProvider = timeProvider;
        this.redis = redis;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${tb.trade.timeout-close-interval:PT30S}")
    public void run() {
        StringRedisTemplate rt = redis.getIfAvailable();
        String token = UUID.randomUUID().toString();
        boolean locked = false;
        if (rt != null) {
            try {
                Boolean ok = rt.opsForValue().setIfAbsent(LOCK_KEY, token, Duration.ofSeconds(60));
                locked = Boolean.TRUE.equals(ok);
                if (!locked) return;
            } catch (Exception e) {
                log.warn("redis unavailable, run timeout close without lock: {}", e.getMessage());
            }
        }
        try {
            List<Order> list = orderRepository.findByStatusAndPayDeadlineLessThanEqual(
                    "PENDING_PAYMENT", timeProvider.now(), PageRequest.of(0, batchSize));
            for (Order o : list) {
                try {
                    timeoutService.closeOne(o.orderNo);
                } catch (Exception e) {
                    log.error("timeout close failed orderNo={}", o.orderNo, e);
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
