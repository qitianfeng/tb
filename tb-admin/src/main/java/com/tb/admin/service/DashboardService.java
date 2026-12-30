package com.tb.admin.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class DashboardService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final JdbcTemplate jdbcTemplate;

    public DashboardService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Map<String, Object> summary() {
        LocalDate today = LocalDate.now(ZONE);
        Instant start = today.atStartOfDay(ZONE).toInstant();
        Instant end = today.plusDays(1).atStartOfDay(ZONE).toInstant();
        Long todayOrderCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE created_at >= ? AND created_at < ?", Long.class, start, end);
        Long todayGmv = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(pay_amount), 0) FROM orders WHERE paid_at >= ? AND paid_at < ?", Long.class, start, end);
        Long pendingArbitrationCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM refund WHERE status = 'ARBITRATING'", Long.class);
        Long pendingShopCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM shop WHERE status = 'PENDING_REVIEW'", Long.class);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("todayOrderCount", todayOrderCount == null ? 0 : todayOrderCount);
        m.put("todayGmv", todayGmv == null ? 0 : todayGmv);
        m.put("pendingArbitrationCount", pendingArbitrationCount == null ? 0 : pendingArbitrationCount);
        m.put("pendingShopCount", pendingShopCount == null ? 0 : pendingShopCount);
        return m;
    }
}
