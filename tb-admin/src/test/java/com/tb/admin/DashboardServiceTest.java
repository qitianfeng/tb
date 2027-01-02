package com.tb.admin;

import com.tb.admin.service.DashboardService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DashboardServiceTest {
    private static class StubJdbc extends JdbcTemplate {
        final List<String> sqls = new ArrayList<>();
        final List<Object[]> args = new ArrayList<>();
        final List<Long> results;

        StubJdbc(Long... results) {
            this.results = java.util.Arrays.asList(results);
        }

        @Override
        public <T> T queryForObject(String sql, Class<T> requiredType, Object... args) {
            sqls.add(sql);
            this.args.add(args);
            return requiredType.cast(results.get(sqls.size() - 1));
        }

        @Override
        public <T> T queryForObject(String sql, Class<T> requiredType) {
            sqls.add(sql);
            this.args.add(new Object[0]);
            return requiredType.cast(results.get(sqls.size() - 1));
        }
    }

    @Test
    void summaryReturnsAllFourMetrics() {
        StubJdbc jdbc = new StubJdbc(10L, 5000L, 2L, 3L);
        Map<String, Object> resp = new DashboardService(jdbc).summary();
        assertEquals(10L, resp.get("todayOrderCount"));
        assertEquals(5000L, resp.get("todayGmv"));
        assertEquals(2L, resp.get("pendingArbitrationCount"));
        assertEquals(3L, resp.get("pendingShopCount"));
        assertEquals(4, jdbc.sqls.size());

        Instant start = LocalDate.now(ZoneId.of("Asia/Shanghai")).atStartOfDay(ZoneId.of("Asia/Shanghai")).toInstant();
        Instant end = start.plusSeconds(24 * 3600);
        assertTrue(jdbc.sqls.get(0).contains("created_at >= ? AND created_at < ?"));
        assertEquals(start, jdbc.args.get(0)[0]);
        assertEquals(end, jdbc.args.get(0)[1]);
        assertTrue(jdbc.sqls.get(1).contains("COALESCE(SUM(pay_amount), 0)"));
        assertTrue(jdbc.sqls.get(2).contains("status = 'ARBITRATING'"));
        assertTrue(jdbc.sqls.get(3).contains("status = 'PENDING_REVIEW'"));
    }

    @Test
    void nullAggregatesBecomeZero() {
        StubJdbc jdbc = new StubJdbc(null, null, null, null);
        Map<String, Object> resp = new DashboardService(jdbc).summary();
        assertEquals(0L, resp.get("todayOrderCount"));
        assertEquals(0L, resp.get("todayGmv"));
        assertEquals(0L, resp.get("pendingArbitrationCount"));
        assertEquals(0L, resp.get("pendingShopCount"));
    }
}
