package com.tb.app.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.tb.refund.job.RefundArbitrationJob;
import com.tb.trade.job.AutoConfirmJob;
import com.tb.trade.job.OrderTimeoutCloseJob;
import com.tb.trade.service.OrderTimeoutService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TC-INT-010~013：超时关单释放库存、10 天自动确认、48h 退款转仲裁、迟到支付退款，
 * 同时验证 Redis 任务锁与数据库状态/流水的一致性。
 */
class RecoveryJobsIT extends AbstractIntegrationIT {

    @Autowired
    OrderTimeoutCloseJob timeoutCloseJob;

    @Autowired
    OrderTimeoutService orderTimeoutService;

    @Autowired
    AutoConfirmJob autoConfirmJob;

    @Autowired
    RefundArbitrationJob refundArbitrationJob;

    @Test
    void timeoutCloseJobReleasesStockClosesPaymentAndRespectsRedisLock() {
        Account admin = admin();
        Account merchant = registerAndLogin("13900000091", "超时商家");
        Account buyer = registerAndLogin("13900000092", "超时买家");
        long leaf = createLeafCategory(admin, "超时");
        createActiveShop(merchant, admin, leaf, "超时店" + (System.nanoTime() % 100000), 0);
        ProductFixture product = createSimpleProduct(merchant, leaf, "超时商品" + (System.nanoTime() % 100000), 1000, 5);
        String orderNo = buyNow(buyer, product.skuS(), 2, "it-timeout-" + System.nanoTime());
        JsonNode payment = ok(call("POST", "/api/orders/" + orderNo + "/payments", buyer.token(), Map.of(), Map.of()));
        String paymentNo = payment.path("paymentNo").asText();
        jdbc.update("UPDATE orders SET pay_deadline = DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 1 MINUTE) WHERE order_no = ?", orderNo);
        assertEquals(2, jdbc.queryForObject("SELECT locked FROM sku WHERE id = ?", Integer.class, product.skuS()));

        // Redis 锁被其他实例持有时任务跳过
        redis.opsForValue().set("job:lock:OrderTimeoutCloseJob", "held-by-test");
        timeoutCloseJob.run();
        assertEquals("PENDING_PAYMENT", jdbc.queryForObject("SELECT status FROM orders WHERE order_no = ?", String.class, orderNo));
        assertEquals("INIT", jdbc.queryForObject("SELECT status FROM payment WHERE payment_no = ?", String.class, paymentNo));
        redis.delete("job:lock:OrderTimeoutCloseJob");

        timeoutCloseJob.run();
        assertEquals("CANCELLED", jdbc.queryForObject("SELECT status FROM orders WHERE order_no = ?", String.class, orderNo));
        assertEquals("PAY_TIMEOUT", jdbc.queryForObject("SELECT cancel_reason FROM orders WHERE order_no = ?", String.class, orderNo));
        assertEquals("CLOSED", jdbc.queryForObject("SELECT status FROM payment WHERE payment_no = ?", String.class, paymentNo));
        assertNotNull(jdbc.queryForObject("SELECT closed_at FROM payment WHERE payment_no = ?", java.sql.Timestamp.class, paymentNo));
        Map<String, Object> sku = jdbc.queryForMap("SELECT stock, locked, sold FROM sku WHERE id = ?", product.skuS());
        assertEquals(5, ((Number) sku.get("stock")).intValue());
        assertEquals(0, ((Number) sku.get("locked")).intValue());
        assertEquals(0, ((Number) sku.get("sold")).intValue());
        assertEquals(1L, count("SELECT COUNT(*) FROM stock_flow WHERE source_no = ? AND sku_id = ? AND change_type = 'RELEASE'",
                orderNo, product.skuS()));
        assertEquals(1L, count("SELECT COUNT(*) FROM order_status_log WHERE order_no = ? AND action = 'TIMEOUT_CLOSE'", orderNo));
        assertNull(redis.opsForValue().get("job:lock:OrderTimeoutCloseJob"), "任务结束应释放 Redis 锁");
        awaitCount("SELECT COUNT(*) FROM message WHERE user_id = ? AND type = 'ORDER_CLOSED' AND biz_no = ?",
                1, buyer.userId(), orderNo);

        // 再次执行幂等：不重复释放
        assertFalse(orderTimeoutService.closeOne(orderNo));
        assertEquals(1L, count("SELECT COUNT(*) FROM stock_flow WHERE source_no = ? AND change_type = 'RELEASE'", orderNo));
        assertEquals(0, jdbc.queryForObject("SELECT locked FROM sku WHERE id = ?", Integer.class, product.skuS()));
    }

    @Test
    void autoConfirmJobCompletesOnlyShippedOrdersOlderThanTenDays() {
        Account admin = admin();
        Account merchant = registerAndLogin("13900000101", "确认商家");
        Account buyer = registerAndLogin("13900000102", "确认买家");
        long leaf = createLeafCategory(admin, "确认");
        createActiveShop(merchant, admin, leaf, "确认店" + (System.nanoTime() % 100000), 0);
        ProductFixture product = createSimpleProduct(merchant, leaf, "确认商品" + (System.nanoTime() % 100000), 1000, 5);

        String oldOrder = buyNow(buyer, product.skuS(), 1, "it-auto-old-" + System.nanoTime());
        payOrder(buyer, oldOrder);
        ok(call("POST", "/api/merchant/orders/" + oldOrder + "/ship", merchant.token(),
                Map.of("logisticsCompany", "SF", "trackingNo", "SFOLD" + System.nanoTime()), Map.of()));
        String freshOrder = buyNow(buyer, product.skuS(), 1, "it-auto-new-" + System.nanoTime());
        payOrder(buyer, freshOrder);
        ok(call("POST", "/api/merchant/orders/" + freshOrder + "/ship", merchant.token(),
                Map.of("logisticsCompany", "SF", "trackingNo", "SFNEW" + System.nanoTime()), Map.of()));

        jdbc.update("UPDATE orders SET shipped_at = DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 11 DAY) WHERE order_no = ?", oldOrder);
        jdbc.update("UPDATE orders SET shipped_at = DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 9 DAY) WHERE order_no = ?", freshOrder);

        autoConfirmJob.run();
        assertEquals("COMPLETED", jdbc.queryForObject("SELECT status FROM orders WHERE order_no = ?", String.class, oldOrder));
        assertNotNull(jdbc.queryForObject("SELECT completed_at FROM orders WHERE order_no = ?", java.sql.Timestamp.class, oldOrder));
        assertEquals("SHIPPED", jdbc.queryForObject("SELECT status FROM orders WHERE order_no = ?", String.class, freshOrder));
        assertEquals(1L, count("SELECT COUNT(*) FROM order_status_log WHERE order_no = ? AND action = 'AUTO_CONFIRM'", oldOrder));
        assertEquals(0L, count("SELECT COUNT(*) FROM order_status_log WHERE order_no = ? AND action = 'AUTO_CONFIRM'", freshOrder));
        awaitCount("SELECT COUNT(*) FROM message WHERE user_id = ? AND type = 'ORDER_COMPLETED' AND biz_no = ?",
                1, buyer.userId(), oldOrder);
        awaitCount("SELECT COUNT(*) FROM message WHERE user_id = ? AND type = 'ORDER_COMPLETED' AND biz_no = ?",
                1, merchant.userId(), oldOrder);
        assertNull(redis.opsForValue().get("job:lock:AutoConfirmJob"), "任务结束应释放 Redis 锁");
    }

    @Test
    void refundArbitrationJobTransfersExpiredRefundAndAdminArbitrates() {
        Account admin = admin();
        Account merchant = registerAndLogin("13900000111", "仲裁商家");
        Account buyer = registerAndLogin("13900000112", "仲裁买家");
        long leaf = createLeafCategory(admin, "仲裁");
        createActiveShop(merchant, admin, leaf, "仲裁店" + (System.nanoTime() % 100000), 0);
        ProductFixture product = createSimpleProduct(merchant, leaf, "仲裁商品" + (System.nanoTime() % 100000), 1000, 5);
        String orderNo = buyNow(buyer, product.skuS(), 1, "it-arb-" + System.nanoTime());
        payOrder(buyer, orderNo);
        String refundNo = ok(call("POST", "/api/orders/" + orderNo + "/refunds", buyer.token(),
                Map.of("reason", "等待仲裁"), Map.of())).path("refundNo").asText();
        jdbc.update("UPDATE refund SET deadline = DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 1 MINUTE) WHERE refund_no = ?", refundNo);

        // Redis 锁生效：锁被占用时任务不处理
        redis.opsForValue().set("job:lock:RefundArbitrationJob", "held-by-test");
        refundArbitrationJob.run();
        assertEquals("PENDING_MERCHANT", jdbc.queryForObject("SELECT status FROM refund WHERE refund_no = ?", String.class, refundNo));
        redis.delete("job:lock:RefundArbitrationJob");

        refundArbitrationJob.run();
        assertEquals("ARBITRATING", jdbc.queryForObject("SELECT status FROM refund WHERE refund_no = ?", String.class, refundNo));
        assertNull(redis.opsForValue().get("job:lock:RefundArbitrationJob"), "任务结束应释放 Redis 锁");
        awaitCount("SELECT COUNT(*) FROM message WHERE user_id = ? AND type = 'ARBITRATION_TRANSFERRED' AND biz_no = ?",
                1, buyer.userId(), refundNo);
        awaitCount("SELECT COUNT(*) FROM message WHERE user_id = ? AND type = 'ARBITRATION_TRANSFERRED' AND biz_no = ?",
                1, admin.userId(), refundNo);

        JsonNode arbitrated = ok(call("POST", "/api/admin/refunds/" + refundNo + "/arbitrate", admin.token(),
                Map.of("approved", true), Map.of()));
        assertEquals("REFUNDED", arbitrated.path("status").asText());
        assertEquals("REFUNDED", arbitrated.path("orderStatus").asText());
        assertEquals("REFUNDED", jdbc.queryForObject("SELECT status FROM orders WHERE order_no = ?", String.class, orderNo));
        assertEquals(0L, count("SELECT COUNT(*) FROM sku WHERE id = ? AND sold <> 0", product.skuS()));
        assertEquals(1L, count("SELECT COUNT(*) FROM stock_flow WHERE source_no = ? AND sku_id = ? AND change_type = 'RESTOCK'",
                refundNo, product.skuS()));
        assertEquals(1L, count("SELECT COUNT(*) FROM audit_log WHERE action = 'ARBITRATION_AGREE' AND object_id = ? AND result = 'APPROVED'",
                refundNo));
        awaitCount("SELECT COUNT(*) FROM message WHERE user_id = ? AND type = 'REFUND_AGREED' AND biz_no = ?",
                1, buyer.userId(), refundNo);
    }

    @Test
    void latePaymentAfterTimeoutCreatesRefundedRecordWithoutRestock() throws Exception {
        Account admin = admin();
        Account merchant = registerAndLogin("13900000121", "迟到商家");
        Account buyer = registerAndLogin("13900000122", "迟到买家");
        long leaf = createLeafCategory(admin, "迟到");
        createActiveShop(merchant, admin, leaf, "迟到店" + (System.nanoTime() % 100000), 0);
        ProductFixture product = createSimpleProduct(merchant, leaf, "迟到商品" + (System.nanoTime() % 100000), 1300, 5);
        String orderNo = buyNow(buyer, product.skuS(), 1, "it-late-" + System.nanoTime());
        JsonNode payment = ok(call("POST", "/api/orders/" + orderNo + "/payments", buyer.token(), Map.of(), Map.of()));
        String paymentNo = payment.path("paymentNo").asText();
        long amount = payment.path("amount").asLong();
        jdbc.update("UPDATE orders SET pay_deadline = DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 1 MINUTE) WHERE order_no = ?", orderNo);
        timeoutCloseJob.run();
        assertEquals("CANCELLED", jdbc.queryForObject("SELECT status FROM orders WHERE order_no = ?", String.class, orderNo));
        assertEquals("CLOSED", jdbc.queryForObject("SELECT status FROM payment WHERE payment_no = ?", String.class, paymentNo));

        String notifyId = "IT-LATE-" + System.nanoTime();
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        String signature = hmacHex(paymentNo + "|" + amount + "|" + notifyId + "|" + timestamp);
        Map<String, Object> body = Map.of("notifyId", notifyId, "paymentNo", paymentNo, "amount", amount, "result", "SUCCESS");
        Map<String, String> headers = Map.of("X-Pay-Signature", signature, "X-Pay-Timestamp", timestamp);
        ok(call("POST", "/api/payments/notify", null, body, headers));

        assertEquals("SUCCESS", jdbc.queryForObject("SELECT status FROM payment WHERE payment_no = ?", String.class, paymentNo));
        assertEquals("CANCELLED", jdbc.queryForObject("SELECT status FROM orders WHERE order_no = ?", String.class, orderNo));
        Map<String, Object> refund = jdbc.queryForMap(
                "SELECT type, status, restock_required, amount FROM refund WHERE order_no = ? AND type = 'LATE_PAYMENT_AFTER_CLOSE'",
                orderNo);
        assertEquals("LATE_PAYMENT_AFTER_CLOSE", refund.get("type"));
        assertEquals("REFUNDED", refund.get("status"));
        assertEquals(Boolean.FALSE, refund.get("restock_required"));
        assertEquals(amount, ((Number) refund.get("amount")).longValue());
        assertEquals(1L, count("SELECT COUNT(*) FROM audit_log WHERE action = 'LATE_PAYMENT_REFUND' AND result = 'SUCCESS'"));
        awaitCount("SELECT COUNT(*) FROM message WHERE user_id = ? AND type = 'LATE_PAYMENT_REFUNDED'",
                1, buyer.userId());
        Map<String, Object> sku = jdbc.queryForMap("SELECT stock, locked, sold FROM sku WHERE id = ?", product.skuS());
        assertEquals(5, ((Number) sku.get("stock")).intValue());
        assertEquals(0, ((Number) sku.get("locked")).intValue());
        assertEquals(0, ((Number) sku.get("sold")).intValue());
        assertEquals(0L, count("SELECT COUNT(*) FROM stock_flow WHERE sku_id = ? AND change_type = 'RESTOCK'", product.skuS()));

        // 重复回调不重复生成迟到退款
        ok(call("POST", "/api/payments/notify", null, body, headers));
        assertEquals(1L, count("SELECT COUNT(*) FROM refund WHERE order_no = ? AND type = 'LATE_PAYMENT_AFTER_CLOSE'", orderNo));
    }

    private long count(String sql, Object... args) {
        Long v = jdbc.queryForObject(sql, Long.class, args);
        return v == null ? 0 : v;
    }

    private String hmacHex(String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(CALLBACK_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] bytes = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
