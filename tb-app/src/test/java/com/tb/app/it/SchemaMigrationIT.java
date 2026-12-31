package com.tb.app.it;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TC-INT-001：在真实 MySQL 8 上验证 Flyway V1~V6 迁移、25 张业务表与管理员种子数据。
 */
class SchemaMigrationIT extends AbstractIntegrationIT {

    @Test
    void migratesSchemaAndSeedsPlatformAdmin() {
        List<String> tables = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE()", String.class);
        long businessTables = tables.stream().filter(t -> !t.startsWith("flyway")).count();
        assertEquals(25, businessTables, "业务表数量应为 25");
        assertTrue(tables.contains("orders"));
        assertTrue(tables.contains("payment_notify_log"));
        assertTrue(tables.contains("sms_send_log"));
        assertTrue(tables.contains("audit_log"));
        assertTrue(tables.contains("idempotency_record"));

        List<String> versions = jdbc.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success = 1 ORDER BY installed_rank", String.class);
        assertEquals(List.of("1", "2", "3", "4", "5", "6"), versions);

        Long adminId = jdbc.queryForObject("SELECT id FROM `user` WHERE phone = ?", Long.class, ADMIN_PHONE);
        List<String> roles = jdbc.queryForList("SELECT role FROM user_role WHERE user_id = ?", String.class, adminId);
        assertTrue(roles.contains("PLATFORM_ADMIN"), "应写入平台管理员角色");
    }
}
