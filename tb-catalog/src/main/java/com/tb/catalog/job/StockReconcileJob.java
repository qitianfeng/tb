package com.tb.catalog.job;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 库存对账（只告警不改数）：每日 04:00 扫描负库存/超占数据。
 * 对应架构 DR-M-01 与 SPEC-028 的对账告警口径。
 */
@Component
@ConditionalOnProperty(name = "tb.inventory.reconcile-enabled", havingValue = "true", matchIfMissing = true)
public class StockReconcileJob {
    private static final Logger log = LoggerFactory.getLogger(StockReconcileJob.class);
    private final JdbcTemplate jdbcTemplate;

    public StockReconcileJob(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Scheduled(cron = "${tb.inventory.reconcile-cron:0 0 4 * * *}")
    public void run() {
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT id, stock, locked, sold FROM sku WHERE stock < 0 OR locked < 0 OR sold < 0 OR stock < locked + sold");
            if (!rows.isEmpty()) {
                log.error("stock reconcile anomaly count={} detail={}", rows.size(), rows);
            }
        } catch (Exception e) {
            log.warn("stock reconcile failed: {}", e.getMessage());
        }
    }
}
