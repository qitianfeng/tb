package com.tb.refund;

import com.tb.common.spi.TimeProvider;
import com.tb.refund.domain.Refund;
import com.tb.refund.job.RefundArbitrationJob;
import com.tb.refund.repository.RefundRepository;
import com.tb.refund.service.RefundService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RefundArbitrationJobTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private RefundRepository refundRepository;
    private RefundService refundService;
    private StringRedisTemplate redis;
    private ValueOperations<String, String> valueOps;
    private ObjectProvider<StringRedisTemplate> redisProvider;

    private String capturedToken;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        refundRepository = mock(RefundRepository.class);
        refundService = mock(RefundService.class);
        redis = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        redisProvider = mock(ObjectProvider.class);
        when(redisProvider.getIfAvailable()).thenReturn(redis);
    }

    private static Refund refund(String no) {
        Refund r = new Refund();
        r.refundNo = no;
        return r;
    }

    private RefundArbitrationJob job(ObjectProvider<StringRedisTemplate> provider) {
        return new RefundArbitrationJob(refundRepository, refundService, () -> NOW, provider, 200);
    }

    @Test
    void acquiresLockWithTokenAndDeletesOnlyMatchingToken() {
        when(valueOps.setIfAbsent(eq("job:lock:RefundArbitrationJob"), anyString(), any(Duration.class)))
                .thenAnswer(inv -> {
                    capturedToken = inv.getArgument(1);
                    return true;
                });
        when(valueOps.get("job:lock:RefundArbitrationJob")).thenAnswer(inv -> capturedToken);
        when(refundRepository.findByStatusAndDeadlineLessThanEqual(eq("PENDING_MERCHANT"), eq(NOW), any()))
                .thenReturn(List.of(refund("R1")));

        job(redisProvider).run();

        verify(refundService).transferOne("R1");
        verify(redis).delete("job:lock:RefundArbitrationJob");
    }

    @Test
    void skipsWhenLockNotAcquired() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);
        job(redisProvider).run();
        verify(refundRepository, never()).findByStatusAndDeadlineLessThanEqual(anyString(), any(), any());
        verify(refundService, never()).transferOne(anyString());
        verify(redis, never()).delete(anyString());
    }

    @Test
    void proceedsWithoutLockWhenRedisUnavailable() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new RuntimeException("redis down"));
        when(refundRepository.findByStatusAndDeadlineLessThanEqual(eq("PENDING_MERCHANT"), eq(NOW), any()))
                .thenReturn(List.of(refund("R1")));
        job(redisProvider).run();
        verify(refundService).transferOne("R1");
        verify(redis, never()).delete(anyString());
    }

    @Test
    void doesNotDeleteLockWhenTokenChanged() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        when(valueOps.get("job:lock:RefundArbitrationJob")).thenReturn("someone-else");
        when(refundRepository.findByStatusAndDeadlineLessThanEqual(eq("PENDING_MERCHANT"), eq(NOW), any()))
                .thenReturn(List.of());
        job(redisProvider).run();
        verify(redis, never()).delete(anyString());
    }

    @Test
    void continuesWhenOneTransferFails() {
        @SuppressWarnings("unchecked")
        ObjectProvider<StringRedisTemplate> noRedis = mock(ObjectProvider.class);
        when(noRedis.getIfAvailable()).thenReturn(null);
        when(refundRepository.findByStatusAndDeadlineLessThanEqual(eq("PENDING_MERCHANT"), eq(NOW), any()))
                .thenReturn(List.of(refund("R1"), refund("R2")));
        doThrow(new RuntimeException("boom")).when(refundService).transferOne("R1");

        job(noRedis).run();
        verify(refundService).transferOne("R1");
        verify(refundService).transferOne("R2");
    }
}
